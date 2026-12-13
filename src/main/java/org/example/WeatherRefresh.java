package org.example;

import java.time.Duration;
import java.time.Instant;

final class WeatherRefresh {
    static final Duration PERIOD = Duration.ofHours(2);
    private static final Duration RECENT = Duration.ofMinutes(5);
    private Instant started, completed;

    boolean due(Instant now) {
        return started == null || !now.isBefore(started.plus(PERIOD));
    }

    boolean recentlyChecked(Instant now) {
        return completed != null && now.isBefore(completed.plus(RECENT));
    }

    void started(Instant when) { started = when; }
    // A failed request counts as a check too; a phrase must not get stuck retrying offline.
    void completed(Instant when) { completed = when; }
}
