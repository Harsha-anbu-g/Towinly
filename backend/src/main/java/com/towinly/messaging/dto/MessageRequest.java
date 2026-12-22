package com.towinly.messaging.dto;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.towinly.common.enums.MessageType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MessageRequest {
    @NotBlank
    @Size(max = 2000)
    private String content;
    @JsonSetter(nulls = Nulls.SKIP)
    private MessageType type = MessageType.TEXT;
}
