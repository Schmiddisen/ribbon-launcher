package app.ribbon.home;

import static org.junit.Assert.assertEquals;

import java.util.TimeZone;
import org.junit.Test;

public class DaysTest {
    private static Days read(int today, int... minutesUpToToday) {
        Days d = new Days(today);
        for (int i = 0; i < minutesUpToToday.length; i++) if (minutesUpToToday[i] > 0) d.add(today - minutesUpToToday.length + 1 + i, minutesUpToToday[i] * 60);
        return d;
    }

    @Test public void daysStartAtLocalMidnight() {
        TimeZone berlin = TimeZone.getTimeZone("Europe/Berlin");
        long newYear = 1798758000_000L; // 1 January 2027, 0:00 in Berlin, still December in UTC
        int day = Days.of(newYear, berlin);
        assertEquals(20819, day);
        assertEquals(day - 1, Days.of(newYear - 1, berlin));
        assertEquals(day - 1, Days.of(newYear, TimeZone.getTimeZone("UTC")));
        assertEquals(5, Days.weekday(day)); // a Friday
    }

    @Test public void aDayThatIsNotOverKeepsTheStreak() {
        assertEquals(3, read(100, 0, 5, 9, 12, 0).streak());
        assertEquals(4, read(100, 0, 5, 9, 12, 1).streak());
        assertEquals(0, read(100, 5, 5, 0, 0).streak());
        assertEquals(3, read(100, 5, 5, 5, 0, 7, 7).bestStreak());
        assertEquals(0, new Days(100).bestStreak());
    }

    @Test public void finishesAtTheRecentPace() {
        Days d = read(100, 30, 30, 30, 30);
        assertEquals(100, d.finish(20 * 60));
        assertEquals(102, d.finish(75 * 60));
        assertEquals(-1, d.finish(0));
        assertEquals(-1, d.finish(10_000 * 60)); // too far away to mean anything
        assertEquals(-1, read(100, 2).finish(600)); // too little to know a pace
    }
}
