package com.towinly.common.service;

import com.towinly.common.entity.User;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneOffset;

/** The age other people see, and the age a member has to be. */
public final class Ages {

    public static final String ADULTS_ONLY = "Towinly is for people aged 18 and over.";
    private static final int ADULT = 18;

    private Ages() {}

    /** Worked out from the birth date when there is one, so it changes on the birthday. */
    public static Integer shown(User user, Integer typed) {
        LocalDate born = user.getDateOfBirth();
        return born == null ? typed : Integer.valueOf(Period.between(born, LocalDate.now(ZoneOffset.UTC)).getYears());
    }

    /** Counts the birthday from the moment it begins anywhere. A missing or future date is not judged here. */
    public static boolean isUnder18(LocalDate born) {
        LocalDate today = LocalDate.now(ZoneOffset.ofHours(14));
        return born != null && !born.isAfter(today) && born.plusYears(ADULT).isAfter(today);
    }
}
