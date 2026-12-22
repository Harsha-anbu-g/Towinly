package com.towinly.profile.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class PhoneUpdateRequest {
    @NotBlank
    @Size(max = 30)
    private String phone;
}
