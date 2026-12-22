package com.towinly.common.service;

import com.towinly.common.entity.User;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Which calendar day it is where a member lives, close enough to tell today's check-in from
 * yesterday's. Read from their saved place, then their country code, then the server's own day.
 */
public final class MemberDay {

    private static final double DEGREES_PER_HOUR = 15.0;
    private static final int INDIA_HOURS = 5;
    private static final int EASTERN_CANADA_HOURS = -5;

    private MemberDay() {}

    public static LocalDate today(User member) {
        return today(member, Clock.systemUTC());
    }

    static LocalDate today(User member, Clock clock) {
        return clock.instant().atOffset(ZoneOffset.ofHours(hoursFromUtc(member))).toLocalDate();
    }

    private static int hoursFromUtc(User member) {
        if (member == null) return 0;
        if (member.getLocationLng() != null) {
            return (int) Math.round(member.getLocationLng().doubleValue() / DEGREES_PER_HOUR);
        }
        String phone = member.getPhone();
        if (phone != null && phone.startsWith("+91")) return INDIA_HOURS;
        if (phone != null && phone.startsWith("+1")) return EASTERN_CANADA_HOURS;
        return 0;
    }
}
