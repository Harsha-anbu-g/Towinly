package com.towinly.passon.dto;

import java.time.LocalDateTime;
import java.util.UUID;

/** One key this person holds: whose box it is for, and the day they said yes. */
public record HeldKeyResponse(
        UUID id,
        UUID ownerId,
        String ownerName,
        LocalDateTime since
) {
}
