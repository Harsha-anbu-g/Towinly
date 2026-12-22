package com.towinly.messaging.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.common.enums.MessageChannel;
import com.towinly.messaging.dto.MessageResponse;
import com.towinly.messaging.service.MessageService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MessageControllerTest {
    @Test
    void rechecksAccessAndReturnsFreshRowsForAChangedReceipt() throws Exception {
        var service = mock(MessageService.class);
        var controller = new MessageController(service, new ObjectMapper().findAndRegisterModules());
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
        UUID viewer = UUID.randomUUID(), thread = UUID.randomUUID();
        var auth = new UsernamePasswordAuthenticationToken(viewer.toString(), null);
        var row = MessageResponse.builder().id(UUID.randomUUID()).content("hello").build();
        when(service.getHistory(eq(thread), eq(viewer), eq(MessageChannel.MAIN), any(Pageable.class)))
                .thenAnswer(call -> new PageImpl<>(List.of(row), call.getArgument(3), 1));
        String path = "/api/messages/" + thread;
        String tag = mvc.perform(get(path).accept("application/json").principal(auth)).andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
        assertThat(tag).isNotBlank();
        mvc.perform(get(path).accept("application/json").principal(auth).header("If-None-Match", tag))
                .andExpect(status().isNotModified()).andExpect(content().string(""));
        row.setSeenAt(LocalDateTime.now());
        mvc.perform(get(path).accept("application/json").principal(auth).header("If-None-Match", tag))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].seenAt").exists());
        verify(service, times(3)).getHistory(eq(thread), eq(viewer), eq(MessageChannel.MAIN), any());
    }

    @Test
    void aFreshPhotoSignatureAloneKeepsTheFamilyPageUnchanged() throws Exception {
        var service = mock(MessageService.class);
        var controller = new MessageController(service, new ObjectMapper().findAndRegisterModules());
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
        UUID viewer = UUID.randomUUID(), thread = UUID.randomUUID();
        var auth = new UsernamePasswordAuthenticationToken(viewer.toString(), null);
        var row = MessageResponse.builder().id(UUID.randomUUID()).content("note")
                .senderPhotoUrl("https://photos.example/a.jpg?X-Amz-Date=1&X-Amz-Signature=one").build();
        when(service.getHistory(eq(thread), eq(viewer), eq(MessageChannel.FAMILY_UPDATES), any(Pageable.class)))
                .thenAnswer(call -> new PageImpl<>(List.of(row), call.getArgument(3), 1));
        String path = "/api/messages/" + thread + "?channel=FAMILY_UPDATES";
        String tag = mvc.perform(get(path).accept("application/json").principal(auth)).andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
        row.setSenderPhotoUrl("https://photos.example/a.jpg?X-Amz-Date=2&X-Amz-Signature=two");
        mvc.perform(get(path).accept("application/json").principal(auth).header("If-None-Match", tag))
                .andExpect(status().isNotModified());
        row.setSenderPhotoUrl("https://photos.example/b.jpg?X-Amz-Date=2&X-Amz-Signature=two");
        mvc.perform(get(path).accept("application/json").principal(auth).header("If-None-Match", tag))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].senderPhotoUrl").value(
                        "https://photos.example/b.jpg?X-Amz-Date=2&X-Amz-Signature=two"));
    }
}
