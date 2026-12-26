package com.towinly.emergency.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class EmergencyContactRequest {
    @NotBlank @Size(max = 100, message = "That name is too long.")
    private String name;
    @NotBlank
    private String phone;
    @Size(max = 100, message = "That relationship is too long.")
    private String relationship;
    @Min(value = 1, message = "Enter between 1 and 30 days.")
    @Max(value = 30, message = "Enter between 1 and 30 days.")
    private int inactivityDays = 5;
}
