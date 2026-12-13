package org.example;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

final class Activity {
    static final long IDLE_LIMIT = Duration.ofMinutes(5).toMillis();
    private static final long LONG_SESSION = Duration.ofHours(1).toMillis();
    private static final Set<String> PLAYERS = Set.of("Spotify", "VLC", "Яндекс Музыка", "Медиаплеер Windows", "Windows Media Player");
    private final UsageStore store;
    private Instant lastWall;
    private long lastNanos;
    private String previousApp;
    private Set<String> previousBackground = Set.of();
    private long sessionMillis;

    Activity(UsageStore store) { this.store = store; }

    boolean record(WindowsDesktop.Sample sample, Set<String> playing, Instant now, long nanos) {
        String active = sample.desktopAvailable() && sample.idleMillis() < IDLE_LIMIT ? sample.foreground() : null;
        Set<String> background = sample.desktopAvailable() ? playing.stream()
            .filter(app -> !app.equals(sample.foreground())).collect(java.util.stream.Collectors.toUnmodifiableSet()) : Set.of();
        long elapsed = (nanos - lastNanos) / 1_000_000;
        boolean continuous = lastWall != null && elapsed > 0 && elapsed <= 3500
            && Math.abs(Duration.between(lastWall, now).toMillis() - elapsed) < 1500;
        if (continuous && active != null && Objects.equals(active, previousApp)) {
            sessionMillis += elapsed;
            if (store != null) store.add(active, UsageStore.Metric.ACTIVE, now.minusMillis(elapsed), now);
        } else {
            sessionMillis = 0;
        }
        if (store != null && continuous) {
            for (String app : background) {
                if (previousBackground.contains(app))
                    store.add(app, UsageStore.Metric.BACKGROUND, now.minusMillis(elapsed), now);
            }
        }
        previousBackground = background;
        previousApp = active;
        lastWall = now;
        lastNanos = nanos;
        return sessionMillis >= LONG_SESSION;
    }

    static boolean hasMedia(String active, Set<String> playing) {
        return !playing.isEmpty() || (active != null && PLAYERS.contains(active));
    }
}
