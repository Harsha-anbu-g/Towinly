package com.towinly.messaging.controller;

import com.towinly.common.enums.MessageChannel;
import com.towinly.messaging.dto.MessageRequest;
import com.towinly.messaging.dto.MessageResponse;
import com.towinly.messaging.service.MessageService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

@RestController
@RequestMapping("/api/messages")
@RequiredArgsConstructor
public class MessageController {

    private final MessageService messageService;
    private final ObjectMapper json;

    @GetMapping("/unread-count")
    public ResponseEntity<Integer> unreadCount(Authentication auth) {
        UUID userId = UUID.fromString(auth.getName());
        return ResponseEntity.ok(messageService.unreadConversationCount(userId));
    }

    @GetMapping("/{connectionId}")
    public ResponseEntity<Page<MessageResponse>> getHistory(
            @PathVariable UUID connectionId,
            @RequestParam(name = "channel", defaultValue = "MAIN") MessageChannel channel,
            @PageableDefault(size = 30, sort = "createdAt") Pageable pageable,
            Authentication auth) {
        UUID userId = UUID.fromString(auth.getName());
        // Re-authorize every read. An unchanged authorized page can skip the response body.
        Page<MessageResponse> page = messageService.getHistory(connectionId, userId, channel, pageable);
        try {
            JsonNode content = json.valueToTree(page.getContent());
            for (JsonNode row : content) {
                JsonNode photo = row.get("senderPhotoUrl");
                if (photo != null && photo.isTextual())
                    ((ObjectNode) row).put("senderPhotoUrl", photo.asText().split("\\?", 2)[0]);
            }
            byte[] rows = json.writeValueAsBytes(content);
            String tag = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(rows));
            return ResponseEntity.ok().eTag("W/\"" + page.getNumber() + "-" + page.getSize() + "-"
                    + page.getTotalElements() + "-" + tag + "\"").body(page);
        } catch (NoSuchAlgorithmException | JsonProcessingException ex) {
            return ResponseEntity.ok(page);
        }
    }

    @PostMapping("/{connectionId}/send")
    public ResponseEntity<MessageResponse> send(
            @PathVariable UUID connectionId,
            @RequestParam(name = "channel", defaultValue = "MAIN") MessageChannel channel,
            @Valid @RequestBody MessageRequest request,
            Authentication auth) {
        UUID userId = UUID.fromString(auth.getName());
        return ResponseEntity.ok(messageService.send(connectionId, userId, channel, request));
    }

    @PostMapping("/{connectionId}/seen")
    public ResponseEntity<Void> markSeen(
            @PathVariable UUID connectionId,
            Authentication auth) {
        UUID userId = UUID.fromString(auth.getName());
        messageService.markSeen(connectionId, userId);
        return ResponseEntity.noContent().build();
    }
}
