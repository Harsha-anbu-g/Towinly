package com.towinly.need.dto;

import com.towinly.common.enums.ApplicationStatus;
import lombok.Builder;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
public class ApplicantDto {
    private UUID helperId;
    private String helperName;
    private String helperPhotoUrl;
    private String message;
    private ApplicationStatus status;
    private LocalDateTime createdAt;
    private Double averageRating;
    private Integer reviewCount;
    private boolean idVerified;
    private boolean phoneVerified;
    private Integer memberSinceYear;
}
