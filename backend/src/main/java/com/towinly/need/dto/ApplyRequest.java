package com.towinly.need.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ApplyRequest {
    @Size(max = 2000)
    private String message;
}
