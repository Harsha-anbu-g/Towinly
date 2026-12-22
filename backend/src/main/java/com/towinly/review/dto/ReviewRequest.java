package com.towinly.review.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class ReviewRequest {

    @NotNull
    private UUID revieweeId;

    private UUID needId;

    @NotNull
    @Min(1) @Max(5)
    private Integer rating;

    @Size(max = 20, message = "Please choose fewer.")
    private List<@Size(max = 100) String> tags;

    @Size(max = 2000)
    private String comment;

    private boolean safetyConcern = false;

    /**
     * Guardian mode: set when a family member is writing this for their parent.
     * Left empty by everyone writing their own. The server checks the parent
     * really did grant that power — this field only names who it is for.
     */
    private UUID onBehalfOfElderId;
}
