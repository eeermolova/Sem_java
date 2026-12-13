package org.example;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;

class CatBehaviorTest {
    @Test void nightSleepRunsFromMidnightToSix() {
        assertFalse(CatBehavior.nighttime(LocalTime.of(23, 59, 59)));
        assertTrue(CatBehavior.nighttime(LocalTime.MIDNIGHT));
        assertTrue(CatBehavior.nighttime(LocalTime.of(5, 59, 59)));
        assertFalse(CatBehavior.nighttime(LocalTime.of(6, 0)));
    }

    @Test void idleActionsIncludeNappingAndGrooming() {
        assertEquals(CatBehavior.IdleAction.NAP, CatBehavior.chooseIdleAction(24));
        assertEquals(CatBehavior.IdleAction.GROOM, CatBehavior.chooseIdleAction(25));
        assertEquals(CatBehavior.IdleAction.GROOM, CatBehavior.chooseIdleAction(74));
        assertEquals(CatBehavior.IdleAction.PEEK, CatBehavior.chooseIdleAction(75));
    }

    @Test void noSpeechDuringNightNapOrIdleAndDuePhraseWaitsForWake() {
        var start = Instant.parse("2026-12-13T00:00:00Z");
        var now = start.plus(Duration.ofHours(2));
        var speech = new SpeechSchedule(start, Duration.ofHours(2));
        var napEnds = now.plusSeconds(18);
        assertTrue(CatBehavior.sleeping(true, false, false, Instant.EPOCH, now, 0));
        assertTrue(CatBehavior.sleeping(false, false, true, Instant.EPOCH, now, 0));
        assertTrue(CatBehavior.sleeping(false, false, false, Instant.EPOCH, now, 120_000));
        assertFalse(speech.ready(now, !CatBehavior.sleeping(false, false, false, napEnds, now, 0)));
        assertTrue(speech.ready(napEnds, !CatBehavior.sleeping(false, false, false, napEnds, napEnds, 0)));
    }

    @Test void nightActionWakesCatForFiveMinutesEvenWithNoFurtherInput() {
        var wake = new CatBehavior.NightWake();
        var now = Instant.parse("2026-12-13T02:00:00Z");
        assertFalse(wake.active(now));
        wake.restart(now);
        var justBeforeSleep = now.plusSeconds(299);
        assertFalse(CatBehavior.sleeping(true, wake.active(justBeforeSleep), false, Instant.EPOCH, justBeforeSleep, 299_000));
        var end = now.plusSeconds(300);
        assertTrue(CatBehavior.sleeping(true, wake.active(end), false, Instant.EPOCH, end, 300_000));
    }

    @Test void anotherActionRestartsWakeAndPuttingCatToBedCancelsIt() {
        var wake = new CatBehavior.NightWake();
        var first = Instant.parse("2026-12-13T02:00:00Z");
        wake.restart(first);
        wake.restart(first.plusSeconds(100));
        assertTrue(wake.active(first.plusSeconds(399)));
        assertFalse(wake.active(first.plusSeconds(400)));
        wake.cancel();
        assertFalse(wake.active(first.plusSeconds(101)));
    }

    @Test void weatherIsDueAfterTwoHoursEvenIfNoPhraseIsShown() {
        var refresh = new WeatherRefresh();
        var start = Instant.parse("2026-12-13T00:00:00Z");
        assertTrue(refresh.due(start));
        assertFalse(refresh.recentlyChecked(start));
        refresh.started(start);
        refresh.completed(start.plusSeconds(10));
        assertFalse(refresh.due(start.plusSeconds(7199)));
        assertTrue(refresh.due(start.plusSeconds(7200)));
        assertFalse(refresh.recentlyChecked(start.plusSeconds(7200)));
        refresh.started(start.plusSeconds(7200));
        refresh.completed(start.plusSeconds(7202));
        assertTrue(refresh.recentlyChecked(start.plusSeconds(7202)));
        assertFalse(refresh.due(start.plusSeconds(7202)));
    }

    @Test void opensReportAboveAndRightAndKeepsSpeechBesideIt() {
        var screen = new Rectangle2D(0, 0, 1280, 720);
        var cat = new Rectangle2D(660, 580, 96, 96);
        var report = OverlayPlacement.report(cat, screen, 420, 487);
        var bubble = OverlayPlacement.speech(cat, screen, report, 242, 92);
        assertTrue(report.getMinX() > cat.getMaxX());
        assertTrue(report.getMaxY() < cat.getMinY());
        assertTrue(screen.contains(report));
        assertTrue(screen.contains(bubble));
        assertFalse(bubble.intersects(report));
        assertFalse(bubble.intersects(cat));
    }

    @Test void keepsCatUncoveredNearEveryMonitorEdge() {
        var screen = new Rectangle2D(-1280, 60, 1280, 680);
        for (double x : new double[]{screen.getMinX(), -600, screen.getMaxX() - 96}) {
            for (double y : new double[]{screen.getMinY(), 320, screen.getMaxY() - 96}) {
                var cat = new Rectangle2D(x, y, 96, 96);
                var report = OverlayPlacement.report(cat, screen, 420, 487);
                assertTrue(screen.contains(report), report.toString());
                assertFalse(report.intersects(cat), cat + "; " + report);
                var bubble = OverlayPlacement.speech(cat, screen, report, 242, 92);
                assertTrue(screen.contains(bubble), bubble.toString());
                assertFalse(bubble.intersects(cat), bubble.toString());
                assertFalse(bubble.intersects(report), bubble.toString());
            }
        }
    }
}
