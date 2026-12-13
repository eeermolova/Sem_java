package org.example;

import static org.example.UsageStore.Metric.ACTIVE;
import static org.example.UsageStore.Metric.BACKGROUND;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UsageStoreTest {
    @TempDir Path temp;
    private static final ZoneId ZONE = ZoneId.of("Europe/Paris");

    @Test void splitsAtLocalMidnightAndKeepsDataAfterRestart() throws Exception {
        var db = temp.resolve("usage.sqlite");
        try (var store = new UsageStore(db, ZONE)) {
            // 23:58:50 local time on the day a daylight-saving transition took place.
            store.add("IDE", ACTIVE, Instant.parse("2026-03-29T21:58:50Z"), Instant.parse("2026-03-29T22:01:10Z"));
        }
        try (var store = new UsageStore(db, ZONE)) {
            var today = LocalDate.of(2026, 3, 30);
            assertEquals(70_000, store.report(ACTIVE, today, 1).getFirst().millis());
            assertEquals(140_000, store.report(ACTIVE, today, 3).getFirst().millis());
            assertTrue(store.report(BACKGROUND, today, 7).isEmpty());
        }
    }

    @Test void dayIsNotLimitedButThreeAndSevenDaysShowTopTen() throws Exception {
        try (var store = new UsageStore(temp.resolve("top.sqlite"), ZONE)) {
            Instant start = Instant.parse("2026-12-13T10:00:00Z");
            LocalDate day = LocalDate.of(2026, 12, 13);
            for (int i = 1; i <= 12; i++) store.add("App " + i, ACTIVE, start, start.plusSeconds(60 + i));
            store.add("Outside the range", ACTIVE, start.minusSeconds(8 * 86400), start.minusSeconds(7 * 86400));
            assertEquals(12, store.report(ACTIVE, day, 1).size());
            var top3 = store.report(ACTIVE, day, 3);
            var top7 = store.report(ACTIVE, day, 7);
            assertEquals(10, top3.size());
            assertEquals(top3, top7);
            assertEquals("App 12", top7.getFirst().app());
            assertEquals("App 3", top7.getLast().app());
        }
    }

    @Test void hidesTotalsBelowAMinuteButPreservesShortSessionsAcrossDaysAndRestarts() throws Exception {
        var db = temp.resolve("short.sqlite");
        var now = Instant.parse("2026-12-13T10:00:00Z");
        var yesterday = now.minusSeconds(86_400);
        var fiveDaysAgo = now.minusSeconds(5 * 86_400);
        var today = now.atZone(ZONE).toLocalDate();
        try (var store = new UsageStore(db, ZONE)) {
            store.add("Calculator", ACTIVE, yesterday, yesterday.plusSeconds(20));
            store.add("Calculator", ACTIVE, fiveDaysAgo, fiveDaysAgo.plusSeconds(20));
            store.add("Calculator", ACTIVE, now, now.plusSeconds(20));
            store.add("Snipping Tool", ACTIVE, now, now.plusMillis(59_999));
            store.add("Calculator", BACKGROUND, now, now.plusMillis(59_999));
            assertTrue(store.report(ACTIVE, today, 1).isEmpty());
            assertTrue(store.report(ACTIVE, today, 3).isEmpty());
            assertEquals(new UsageStore.Row("Calculator", 60_000), store.report(ACTIVE, today, 7).getFirst());
        }
        try (var store = new UsageStore(db, ZONE)) {
            store.add("Calculator", ACTIVE, now.plusSeconds(60), now.plusSeconds(100));
            assertEquals(new UsageStore.Row("Calculator", 60_000), store.report(ACTIVE, today, 1).getFirst());
            assertEquals(new UsageStore.Row("Calculator", 80_000), store.report(ACTIVE, today, 3).getFirst());
            assertEquals(new UsageStore.Row("Calculator", 100_000), store.report(ACTIVE, today, 7).getFirst());
            assertEquals(1, store.report(ACTIVE, today, 7).size());
            assertTrue(store.report(BACKGROUND, today, 7).isEmpty());
        }
    }

    @Test void accountsForForegroundAndMediaIndependentlyAndSkipsIdleAndSuspend() throws Exception {
        try (var store = new UsageStore(temp.resolve("activity.sqlite"), ZONE)) {
            Activity tracker = new Activity(store);
            Instant start = Instant.parse("2026-12-13T10:00:00Z");
            var ide = new WindowsDesktop.Sample(null, "IDE", 10, true);
            var playing = Set.of("Spotify");
            for (int i = 0; i <= 60; i++) tracker.record(ide, playing, start.plusSeconds(i), i * 1_000_000_000L);
            tracker.record(new WindowsDesktop.Sample(null, "IDE", Activity.IDLE_LIMIT, true),
                playing, start.plusSeconds(61), 61_000_000_000L);
            tracker.record(ide, playing, start.plusSeconds(100), 100_000_000_000L);
            var spotify = new WindowsDesktop.Sample(null, "Spotify", 10, true);
            for (int i = 101; i <= 161; i++) tracker.record(spotify, playing, start.plusSeconds(i), i * 1_000_000_000L);
            LocalDate today = start.atZone(ZONE).toLocalDate();
            assertEquals(2, store.report(ACTIVE, today, 1).size());
            assertTrue(store.report(ACTIVE, today, 1).stream().allMatch(row -> row.millis() == 60_000));
            assertEquals(new UsageStore.Row("Spotify", 61_000), store.report(BACKGROUND, today, 1).getFirst());
        }
    }

    @Test void startsNewSessionWhenUserSwitchesApps() {
        Activity tracker = new Activity(null);
        Instant start = Instant.parse("2026-12-13T10:00:00Z");
        var ide = new WindowsDesktop.Sample(null, "IDE", 10, true);
        for (int i = 0; i < 3600; i++)
            assertFalse(tracker.record(ide, Set.of(), start.plusSeconds(i), i * 1_000_000_000L));
        assertTrue(tracker.record(ide, Set.of(), start.plusSeconds(3600), 3600_000_000_000L));
        assertFalse(tracker.record(new WindowsDesktop.Sample(null, "Firefox", 10, true), Set.of(),
            start.plusSeconds(3601), 3601_000_000_000L));
    }
}
