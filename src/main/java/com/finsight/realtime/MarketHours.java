package com.finsight.realtime;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** NSE trading hours: Mon–Fri, 09:15–15:30 IST. (Holidays not modelled.) */
public final class MarketHours {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalTime OPEN = LocalTime.of(9, 15);
    private static final LocalTime CLOSE = LocalTime.of(15, 30);

    private MarketHours() {}

    public static boolean isOpen() {
        ZonedDateTime now = ZonedDateTime.now(IST);
        DayOfWeek d = now.getDayOfWeek();
        if (d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY) {
            return false;
        }
        LocalTime t = now.toLocalTime();
        return !t.isBefore(OPEN) && !t.isAfter(CLOSE);
    }
}
