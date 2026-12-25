package com.towinly.profile.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class TownVisibilityRequest {

    @NotNull
    private Boolean hidden;
}
