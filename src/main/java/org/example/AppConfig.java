package org.example;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import org.slf4j.LoggerFactory;

final class AppConfig {
    private final Properties values = new Properties();
    private final Path file;

    AppConfig(Path home) {
        file = home.resolve("settings.properties");
        if (Files.isRegularFile(file)) {
            try (Reader reader = Files.newBufferedReader(file)) {
                values.load(reader);
            } catch (IOException | IllegalArgumentException e) {
                LoggerFactory.getLogger(AppConfig.class).warn("Could not read settings", e);
            }
        }
    }

    static Path home() {
        String override = System.getProperty("pixelcat.home", System.getenv("PIXELCAT_HOME"));
        if (override != null && !override.isBlank()) return Path.of(override).toAbsolutePath();
        return Path.of(System.getProperty("user.home"), ".pixelcat");
    }

    String city() { return values.getProperty("city", "Москва"); }

    Duration speechInterval() {
        String setting = System.getProperty("pixelcat.speech.seconds", System.getenv("PIXELCAT_SPEECH_SECONDS"));
        try {
            if (setting != null) return Duration.ofSeconds(Math.max(1, Integer.parseInt(setting)));
        } catch (NumberFormatException ignored) {
            LoggerFactory.getLogger(AppConfig.class).warn("Invalid speech interval, using default");
        }
        return Duration.ofHours(2);
    }

    static int testHour() {
        String setting = System.getProperty("pixelcat.test.hour", System.getenv("PIXELCAT_TEST_HOUR"));
        try {
            if (setting != null) {
                int hour = Integer.parseInt(setting);
                if (hour >= 0 && hour <= 23) return hour;
            }
        } catch (NumberFormatException ignored) {
            // An invalid preview setting must not change the normal sleep schedule.
        }
        return -1;
    }

    void saveCity(String city) throws IOException {
        Properties next = new Properties();
        next.putAll(values);
        next.setProperty("city", city);
        try (Writer writer = Files.newBufferedWriter(file)) {
            next.store(writer, "PixelCat");
        }
        values.setProperty("city", city);
    }
}
