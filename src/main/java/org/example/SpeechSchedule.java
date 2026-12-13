package org.example;

import java.time.Duration;
import java.time.Instant;

final class SpeechSchedule {
    private final Duration interval;
    private Instant due;

    SpeechSchedule(Instant started, Duration interval) {
        this.interval = interval;
        due = started.plus(interval);
    }

    boolean ready(Instant now, boolean canSpeak) {
        return canSpeak && !now.isBefore(due);
    }

    void shown(Instant now) { due = now.plus(interval); }
}
