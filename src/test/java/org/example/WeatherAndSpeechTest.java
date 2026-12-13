package org.example;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeatherAndSpeechTest {
    @Test void readsUpcomingRainWithoutMistakingItForCurrentConditions() throws Exception {
        var response = JsonParser.parseString("""
            {"current":{"temperature_2m":18.0,"weather_code":2,"wind_speed_10m":9,"is_day":1},
             "hourly":{"time":[1000,4600,8200],"weather_code":[2,61,63]}}
            """).getAsJsonObject();
        var forecast = Weather.parse(response, new Weather.Place("Москва", 55.75, 37.61), Instant.ofEpochSecond(1100));
        assertEquals("Облачно", forecast.condition());
        assertTrue(forecast.rainSoon());
        assertTrue(Weather.phrase(Map.of(), forecast, false, false).contains("скоро дождь"));
    }

    @Test void rainAndMusicOnlyUseThePlaylistPhraseWhenRelevant() {
        var forecast = new Weather.Forecast(new Weather.Place("Москва", 55.75, 37.61), 15,
            61, 8, true, false, Instant.EPOCH);
        Map<String, String[]> phrases = Map.of("Дождь", new String[]{"Короткая", "Плейлист"},
            "Нет данных", new String[]{"Нет прогноза", "Долгая сессия"});
        assertEquals("Короткая", Weather.phrase(phrases, forecast, false, false));
        assertEquals("Плейлист", Weather.phrase(phrases, forecast, true, true));
        assertTrue(Weather.phrase(phrases, forecast, true, false).contains("чайник"));
        assertEquals("Нет прогноза", Weather.phrase(phrases, null, false, true));
    }

    @Test void weatherCodesAndTemperaturesHavePredictablePriority() {
        assertEquals("Гроза", Weather.classify(95, 30, 40));
        assertEquals("Снег", Weather.classify(85, -4, 10));
        assertEquals("Туман", Weather.classify(45, 22, 8));
        assertEquals("Жара", Weather.classify(0, 29, 9));
        assertEquals("Мороз", Weather.classify(1, -13, 9));
        assertEquals("Ветер", Weather.classify(2, 14, 33));
    }

    @Test void aMissedPhraseWaitsForWakeThenRestartsTwoHourInterval() {
        Instant start = Instant.parse("2026-12-13T08:00:00Z");
        var schedule = new SpeechSchedule(start, Duration.ofHours(2));
        assertFalse(schedule.ready(start.plusSeconds(7199), true));
        assertFalse(schedule.ready(start.plusSeconds(7200), false));
        Instant wake = start.plus(Duration.ofHours(7));
        assertTrue(schedule.ready(wake, true));
        schedule.shown(wake);
        assertFalse(schedule.ready(wake, true));
        assertTrue(schedule.ready(wake.plusSeconds(7200), true));
    }

    @Test void identifiesKnownMediaSessionsWithoutGuessingUnknownIds() {
        assertEquals("Яндекс Музыка", WindowsDesktop.mediaLabel("ru.yandex.desktop.music"));
        assertEquals("Яндекс Музыка", WindowsDesktop.label("яндекс музыка.exe"));
        assertEquals("Spotify", WindowsDesktop.mediaLabel("SpotifyAB.SpotifyMusic_something!Spotify"));
        assertEquals("Firefox", WindowsDesktop.mediaLabel("C:\\Program Files\\Mozilla Firefox\\firefox.exe"));
        assertNull(WindowsDesktop.mediaLabel("Unknown.App_123!App"));
    }
}
