package com.towinly.profile.dto;

import java.util.Arrays;
import java.util.Objects;

/** One interest, language, skill or hobby is a few words. Everybody nearby downloads it. */
final class ListEntries {

    static final int MAX_LETTERS = 100;
    static final String TOO_LONG = "Please use " + MAX_LETTERS + " characters or fewer.";

    private ListEntries() {}

    /** Letters are counted the way the database counts them, so a picture is one letter. */
    static boolean areShort(String[]... lists) {
        return Arrays.stream(lists)
                .filter(Objects::nonNull)
                .flatMap(Arrays::stream)
                .filter(Objects::nonNull)
                .allMatch(entry -> entry.codePointCount(0, entry.length()) <= MAX_LETTERS);
    }
}
