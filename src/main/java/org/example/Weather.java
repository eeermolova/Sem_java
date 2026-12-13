package org.example;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class Weather {
    private static final Set<Integer> RAIN = Set.of(51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82);
    private static final Set<Integer> SNOW = Set.of(71, 73, 75, 77, 85, 86);
    private static final Set<Integer> STORM = Set.of(95, 96, 99);
    record Place(String name, double lat, double lon) {}
    record Forecast(Place place, double temperature, int code, double wind, boolean day,
                    boolean rainSoon, Instant fetchedAt) {
        String condition() { return classify(code, temperature, wind); }
        String summary() {
            return String.format(Locale.ROOT, "%s · %.0f °C · %s", place.name, temperature, condition());
        }
    }

    static final class WeatherException extends Exception {
        WeatherException(String message) { super(message); }
        WeatherException(String message, Throwable cause) { super(message, cause); }
    }
    static final class CityNotFoundException extends Exception {
        CityNotFoundException() { super("Город не найден. Проверь написание."); }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
    private Place cachedPlace;
    private String cachedQuery;

    Forecast fetch(String query) throws WeatherException, CityNotFoundException, InterruptedException {
        if (!query.equalsIgnoreCase(cachedQuery)) {
            var result = json("https://geocoding-api.open-meteo.com/v1/search?count=5&language=ru&name="
                + URLEncoder.encode(query, StandardCharsets.UTF_8));
            var cities = result.getAsJsonArray("results");
            if (cities == null || cities.isEmpty()) throw new CityNotFoundException();
            try {
                var match = cities.get(0).getAsJsonObject();
                for (var entry : cities) {
                    if (entry.getAsJsonObject().get("name").getAsString().equalsIgnoreCase(query)) {
                        match = entry.getAsJsonObject();
                        break;
                    }
                }
                cachedPlace = new Place(match.get("name").getAsString(), match.get("latitude").getAsDouble(),
                    match.get("longitude").getAsDouble());
                cachedQuery = query;
            } catch (RuntimeException e) {
                throw new WeatherException("Неверный ответ поиска города", e);
            }
        }
        var forecast = json("https://api.open-meteo.com/v1/forecast?latitude=" + cachedPlace.lat + "&longitude="
            + cachedPlace.lon + "&current=temperature_2m,weather_code,wind_speed_10m,is_day"
            + "&hourly=weather_code&forecast_days=2&timeformat=unixtime&timezone=GMT");
        return parse(forecast, cachedPlace, Instant.now());
    }

    static Forecast parse(JsonObject weather, Place place, Instant now) throws WeatherException {
        try {
            var current = weather.getAsJsonObject("current");
            var hourly = weather.getAsJsonObject("hourly");
            var times = hourly.getAsJsonArray("time");
            var codes = hourly.getAsJsonArray("weather_code");
            boolean rainSoon = false;
            for (int i = 0; i < times.size(); i++) {
                long offset = times.get(i).getAsLong() - now.getEpochSecond();
                if (offset > 0 && offset <= 3 * 3600 && !codes.get(i).isJsonNull()
                    && RAIN.contains(codes.get(i).getAsInt())) {
                    rainSoon = true;
                    break;
                }
            }
            return new Forecast(place, current.get("temperature_2m").getAsDouble(), current.get("weather_code").getAsInt(),
                current.get("wind_speed_10m").getAsDouble(), current.get("is_day").getAsInt() == 1, rainSoon, now);
        } catch (RuntimeException e) {
            throw new WeatherException("Неверный ответ прогноза", e);
        }
    }

    private JsonObject json(String url) throws WeatherException, InterruptedException {
        try {
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) throw new WeatherException("Open-Meteo: HTTP " + response.statusCode());
            return JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (IOException | JsonParseException | IllegalStateException e) {
            throw new WeatherException("Не удалось получить данные Open-Meteo", e);
        }
    }

    static String classify(int code, double temp, double wind) {
        if (STORM.contains(code)) return "Гроза";
        if (SNOW.contains(code)) return "Снег";
        if (RAIN.contains(code)) return "Дождь";
        if (code == 45 || code == 48) return "Туман";
        if (temp >= 28) return "Жара";
        if (temp <= -12) return "Мороз";
        if (wind >= 30) return "Ветер";
        if (code == 0 || code == 1) return "Ясно";
        return code == 2 || code == 3 ? "Облачно" : "Нет данных";
    }

    static String phrase(Map<String, String[]> phrases, Forecast forecast, boolean longSession, boolean media) {
        String condition = forecast == null ? "Нет данных" : forecast.condition();
        if ("Дождь".equals(condition) && longSession && !media)
            return "Дождь давно стучит в окно. Может, передохнём и поставим чайник?";
        if (forecast != null && forecast.rainSoon && ("Ясно".equals(condition) || "Облачно".equals(condition)))
            return longSession ? "Похоже, скоро дождь. Перерыв и чай?" : "Похоже, скоро дождь. Поставим чайник?";
        if ("Ясно".equals(condition) && !forecast.day)
            return longSession ? "Небо уже тёмное, а экран всё ещё светится. Сделаем паузу?" : "Ясная ночь. Интересно, видно ли звёзды с подоконника?";
        return phrases.get(condition)[longSession ? 1 : 0];
    }
}
