/*
 * $Id$
 *
 * Copyright (C) 2003-2015 JNode.org
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published
 * by the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this library; If not, write to the Free Software Foundation, Inc.,
 * 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.jnode.test.util;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

import org.jnode.util.TimeUtils;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class TimeUtilsTest {

    private static final long DAY_MILLIS = 86400000L;
    private static final long HOUR_MILLIS = 3600000L;
    private static final long MINUTE_MILLIS = 60000L;
    private static final long SECOND_MILLIS = 1000L;

    @Test
    public void testEpoch() {
        assertEquals(0L, TimeUtils.time2millis(1970, 1, 1, 0, 0, 0));
        assertEquals(DAY_MILLIS, TimeUtils.time2millis(1970, 1, 2, 0, 0, 0));
        assertEquals(-SECOND_MILLIS, TimeUtils.time2millis(1969, 12, 31, 23, 59, 59));
    }

    @Test
    public void testDosEpoch() {
        assertEquals(315532800000L, TimeUtils.time2millis(1980, 1, 1, 0, 0, 0));
    }

    @Test
    public void testLeapDay2000() {
        assertEquals(951696000000L, TimeUtils.time2millis(2000, 2, 28, 0, 0, 0));
        assertEquals(951782400000L, TimeUtils.time2millis(2000, 2, 29, 0, 0, 0));
        assertEquals(951868800000L, TimeUtils.time2millis(2000, 3, 1, 0, 0, 0));
        assertEquals(DAY_MILLIS, TimeUtils.time2millis(2000, 3, 1, 0, 0, 0)
            - TimeUtils.time2millis(2000, 2, 29, 0, 0, 0));
        assertEquals(DAY_MILLIS, TimeUtils.time2millis(2000, 2, 29, 0, 0, 0)
            - TimeUtils.time2millis(2000, 2, 28, 0, 0, 0));
    }

    @Test
    public void testJanuaryFebruaryBranch() {
        assertEquals(1704067200000L, TimeUtils.time2millis(2024, 1, 1, 0, 0, 0));
        assertEquals(1705276800000L, TimeUtils.time2millis(2024, 1, 15, 0, 0, 0));
        assertEquals(1706745600000L, TimeUtils.time2millis(2024, 2, 1, 0, 0, 0));
        assertEquals(1709164800000L, TimeUtils.time2millis(2024, 2, 29, 0, 0, 0));
        assertEquals(1709251200000L, TimeUtils.time2millis(2024, 3, 1, 0, 0, 0));
        assertEquals(DAY_MILLIS, TimeUtils.time2millis(2024, 3, 1, 0, 0, 0)
            - TimeUtils.time2millis(2024, 2, 29, 0, 0, 0));
        assertEquals(14 * DAY_MILLIS, TimeUtils.time2millis(2024, 1, 15, 0, 0, 0)
            - TimeUtils.time2millis(2024, 1, 1, 0, 0, 0));
        assertEquals(17 * DAY_MILLIS, TimeUtils.time2millis(2024, 2, 1, 0, 0, 0)
            - TimeUtils.time2millis(2024, 1, 15, 0, 0, 0));
    }

    @Test
    public void testModernDateTime() {
        assertEquals(1798675200000L, TimeUtils.time2millis(2026, 12, 31, 0, 0, 0));
        assertEquals(1798761599000L, TimeUtils.time2millis(2026, 12, 31, 23, 59, 59));
        assertMatchesCalendar(2026, 12, 31, 23, 59, 59);
    }

    @Test
    public void testHoursMinutesSecondsAdditivity() {
        long midnight = TimeUtils.time2millis(2024, 6, 15, 0, 0, 0);
        assertEquals(SECOND_MILLIS, TimeUtils.time2millis(2024, 6, 15, 0, 0, 1) - midnight);
        assertEquals(MINUTE_MILLIS, TimeUtils.time2millis(2024, 6, 15, 0, 1, 0) - midnight);
        assertEquals(HOUR_MILLIS, TimeUtils.time2millis(2024, 6, 15, 1, 0, 0) - midnight);
        assertEquals(HOUR_MILLIS + 2 * MINUTE_MILLIS + 3 * SECOND_MILLIS,
            TimeUtils.time2millis(2024, 6, 15, 1, 2, 3) - midnight);
        assertEquals(23 * HOUR_MILLIS + 59 * MINUTE_MILLIS + 59 * SECOND_MILLIS,
            TimeUtils.time2millis(2024, 6, 15, 23, 59, 59) - midnight);
        assertEquals(SECOND_MILLIS, TimeUtils.time2millis(2024, 6, 16, 0, 0, 0)
            - TimeUtils.time2millis(2024, 6, 15, 23, 59, 59));
        assertEquals(DAY_MILLIS, TimeUtils.time2millis(2024, 6, 16, 0, 0, 0) - midnight);
    }

    @Test
    public void testCenturyLeapYearRules() {
        assertEquals(-2203891200000L, TimeUtils.time2millis(1900, 3, 1, 0, 0, 0));
        assertEquals(DAY_MILLIS, TimeUtils.time2millis(1900, 3, 1, 0, 0, 0)
            - TimeUtils.time2millis(1900, 2, 28, 0, 0, 0));
        assertEquals(DAY_MILLIS, TimeUtils.time2millis(2100, 3, 1, 0, 0, 0)
            - TimeUtils.time2millis(2100, 2, 28, 0, 0, 0));
    }

    @Test
    public void testMatchesCalendarUtc() {
        assertMatchesCalendar(1970, 1, 1, 0, 0, 0);
        assertMatchesCalendar(1980, 1, 1, 0, 0, 0);
        assertMatchesCalendar(2000, 2, 29, 12, 34, 56);
        assertMatchesCalendar(2024, 1, 15, 1, 2, 3);
        assertMatchesCalendar(2024, 2, 29, 23, 59, 59);
        assertMatchesCalendar(2026, 12, 31, 23, 59, 59);
    }

    private static void assertMatchesCalendar(int year, int mon, int day, int hours,
            int mins, int secs) {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        cal.clear();
        cal.set(year, mon - 1, day, hours, mins, secs);
        long millis = TimeUtils.time2millis(year, mon, day, hours, mins, secs);
        assertEquals(year + "-" + mon + "-" + day + " " + hours + ":" + mins + ":" + secs,
            cal.getTimeInMillis(), millis);
        cal.setTimeInMillis(millis);
        assertEquals(year, cal.get(Calendar.YEAR));
        assertEquals(mon - 1, cal.get(Calendar.MONTH));
        assertEquals(day, cal.get(Calendar.DAY_OF_MONTH));
        assertEquals(hours, cal.get(Calendar.HOUR_OF_DAY));
        assertEquals(mins, cal.get(Calendar.MINUTE));
        assertEquals(secs, cal.get(Calendar.SECOND));
        assertEquals(0, cal.get(Calendar.MILLISECOND));
    }
}
