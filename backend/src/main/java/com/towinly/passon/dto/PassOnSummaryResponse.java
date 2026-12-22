package com.towinly.passon.dto;

/** Counts and setup status for the owner's dashboard, without any item text. */
public record PassOnSummaryResponse(long stories, long letters, boolean shut) {}
