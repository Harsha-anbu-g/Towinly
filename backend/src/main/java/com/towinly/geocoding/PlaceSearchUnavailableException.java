package com.towinly.geocoding;

/** The map company did not answer, or too many people are asking it at once. It says nothing about the place. */
public class PlaceSearchUnavailableException extends RuntimeException {

    public static final String MESSAGE = "We can't look up places right now. Please try again in a minute.";

    public PlaceSearchUnavailableException() {
        super(MESSAGE);
    }
}
