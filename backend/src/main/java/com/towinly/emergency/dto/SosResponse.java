package com.towinly.emergency.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What one SOS did, as plain facts for the screens to put into words: how many
 * emergency contacts were texted out of how many, and whether family can see it.
 * message is set only on a refusal (nobody was reached), for callers that read
 * nothing else. unsure is there, and true, only when something else went out that
 * may have arrived. When that is all there is, the counts are left out: nobody knows them.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SosResponse(Integer contactsTexted, Integer contactsTotal, Boolean familyAlerted, Boolean unsure, String message) {
}
