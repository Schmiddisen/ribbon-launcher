package app.ribbon.home;

import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

/** How long you read on each day. Days are counted from 1 January 1970 in the reader's time zone. */
final class Days {
    /** Less than this is opening a book by mistake, not reading. */
    private static final int LEAST = 60;
    final int today;
    private final TreeMap<Integer, Integer> seconds = new TreeMap<>();

    Days(int today) { this.today = today; }

    static int of(long millis, TimeZone zone) { return (int) Math.floorDiv(millis + zone.getOffset(millis), 86_400_000L); }

    static int today() { return of(System.currentTimeMillis(), TimeZone.getDefault()); }

    /** Noon of a day, for formatting it in the default time zone. */
    static long noon(int day) {
        long utc = day * 86_400_000L + 43_200_000L;
        return utc - TimeZone.getDefault().getOffset(utc);
    }

    /** 0 is Sunday. */
    static int weekday(int day) { return Math.floorMod(day + 4, 7); }

    void add(int day, int secs) {
        Integer had = seconds.get(day);
        seconds.put(day, (had == null ? 0 : had) + secs);
    }

    int minutes(int day) {
        Integer s = seconds.get(day);
        return s == null ? 0 : s / 60;
    }

    private boolean read(int day) {
        Integer s = seconds.get(day);
        return s != null && s >= LEAST;
    }

    /** Days in a row up to today. A day that isn't over yet doesn't break the row. */
    int streak() {
        int n = 0;
        for (int d = read(today) ? today : today - 1; read(d); d--) n++;
        return n;
    }

    int bestStreak() {
        int best = 0, n = 0, last = Integer.MIN_VALUE;
        for (int d : seconds.keySet()) {
            if (!read(d)) continue;
            n = d == last + 1 ? n + 1 : 1;
            last = d;
            best = Math.max(best, n);
        }
        return best;
    }

    /** The day a book will be done at the pace of the last two weeks, or -1 if there is no pace or it is far away. */
    int finish(long secondsLeft) {
        if (secondsLeft <= 0 || seconds.isEmpty()) return -1;
        int from = Math.max(today - 14, seconds.firstKey());
        long sum = 0;
        for (int s : seconds.subMap(from, true, today, true).values()) sum += s;
        if (sum < 10 * LEAST) return -1;
        // Today counts only once you have read, so an untouched morning doesn't slow the pace down.
        double perDay = sum / (double) Math.max(1, today - from + (minutes(today) > 0 ? 1 : 0));
        double days = secondsLeft / perDay;
        return days > 120 ? -1 : today + (int) Math.floor(days);
    }

    @Override public String toString() {
        Map.Entry<Integer, Integer> last = seconds.lastEntry();
        return today + "/" + seconds.size() + "/" + (last == null ? 0 : last.getKey() + "=" + last.getValue() / 60);
    }
}
