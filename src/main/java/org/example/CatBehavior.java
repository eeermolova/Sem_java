package org.example;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;

final class CatBehavior {
    enum IdleAction { NAP, GROOM, PEEK }

    private static final long IDLE_LIMIT = Duration.ofMinutes(2).toMillis();
    private static final LocalTime WAKE_TIME = LocalTime.of(6, 0);

    private CatBehavior() {}

    static boolean nighttime(LocalTime now) {
        return now.isBefore(WAKE_TIME);
    }

    static boolean sleeping(boolean night, boolean temporarilyAwake, boolean manual, Instant napEnds,
                            Instant now, long idleMillis) {
        return manual || (!temporarilyAwake && (night || now.isBefore(napEnds) || idleMillis >= IDLE_LIMIT));
    }

    static final class NightWake {
        private Instant until = Instant.EPOCH;

        void restart(Instant now) { until = now.plus(Duration.ofMinutes(5)); }
        boolean active(Instant now) { return now.isBefore(until); }
        void cancel() { until = Instant.EPOCH; }
    }

    static IdleAction chooseIdleAction(int roll) {
        if (roll < 25) return IdleAction.NAP;
        if (roll < 75) return IdleAction.GROOM;
        return IdleAction.PEEK;
    }
}
