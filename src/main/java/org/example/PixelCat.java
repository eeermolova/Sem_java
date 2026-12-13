package org.example;

import com.sun.jna.platform.win32.WinDef.HWND;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.example.Sprites.Pose.*;

public final class PixelCat extends Application {
    private static final Logger LOG = LoggerFactory.getLogger(PixelCat.class);
    private static final long FORECAST_MAX_AGE = Duration.ofHours(2).toMillis();
    private static final String PET_TITLE = "PixelCat-" + UUID.randomUUID();

    private record Context(WindowsDesktop.Sample desktop, boolean longSession, boolean media) {}
    private volatile Context context = new Context(new WindowsDesktop.Sample(null, null, 0, true), false, false);
    private volatile MediaProbe.State media = new MediaProbe.State(false, Set.of());
    private final ScheduledExecutorService tracking = worker("pixelcat-tracking");
    private final ScheduledExecutorService network = worker("pixelcat-weather");
    private final ScheduledExecutorService mediaWorker = worker("pixelcat-media");
    private final Weather weather = new Weather();
    private final WeatherRefresh weatherRefresh = new WeatherRefresh();
    private final CatBehavior.NightWake nightWake = new CatBehavior.NightWake();
    private final ZoneId zone = ZoneId.systemDefault();
    private final int testHour = AppConfig.testHour();
    private WindowsDesktop desktop;
    private HWND petWindow;
    private UsageStore store;
    private AppConfig config;
    private StatsWindow stats;
    private Sprites sprites;
    private Stage pet;
    private Popup bubble;
    private Label bubbleText;
    private ImageView bubbleTail;
    private Timeline beat;
    private SpeechSchedule speech;
    private Weather.Forecast forecast;
    private WindowsDesktop.Window peekTarget;
    private Instant speechEnd = Instant.EPOCH, nextAction = Instant.EPOCH, peekRequestedUntil = Instant.EPOCH;
    private Instant napEnds = Instant.EPOCH;
    private Instant lastPetInput = Instant.EPOCH;
    private double homeX, homeY, dragX, dragY;
    private boolean pressed, dragging, manualSleep, weatherLoading, fullscreen, closed;
    private long reportVersion;
    private int flushTicks;

    @Override public void start(Stage primary) {
        try {
            initialize(primary);
        } catch (Exception | LinkageError e) {
            LOG.error("Could not start PixelCat", e);
            Alert alert = new Alert(Alert.AlertType.ERROR, "Не удалось запустить кошку. Подробности: " + AppConfig.home().resolve("logs/errors.log"));
            alert.setHeaderText("Ошибка запуска");
            alert.showAndWait();
            Platform.exit();
        }
    }

    private void initialize(Stage primary) throws IOException {
        var home = AppConfig.home();
        Files.createDirectories(home);
        config = new AppConfig(home);
        try {
            store = new UsageStore(home.resolve("activity.sqlite"), zone);
        } catch (SQLException e) {
            LOG.error("Could not open the activity database", e);
        }
        if (System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")) {
            try { desktop = new WindowsDesktop(); }
            catch (RuntimeException | LinkageError e) { LOG.warn("Windows tracking could not initialize", e); }
        }
        sprites = new Sprites();
        pet = primary;
        pet.initStyle(StageStyle.TRANSPARENT);
        pet.setTitle(PET_TITLE);
        pet.setResizable(false);
        pet.setAlwaysOnTop(true);
        var petRoot = new javafx.scene.layout.Pane(sprites.view());
        // A transparent Stage/Scene alone does not override Modena's opaque .root background.
        petRoot.setStyle("-fx-background-color: transparent;");
        var petScene = new Scene(petRoot, Sprites.SIZE, Sprites.SIZE, Color.TRANSPARENT);
        petScene.setCursor(Cursor.OPEN_HAND);
        pet.setScene(petScene);
        wireMouse(petScene);
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        homeX = Math.max(screen.getMinX(), screen.getMaxX() - Sprites.SIZE - StatsWindow.WIDTH - 24);
        homeY = screen.getMaxY() - Sprites.SIZE - 16;
        pet.setX(homeX);
        pet.setY(homeY);
        sprites.play(nighttime(Instant.now()) ? SLEEP : SIT, null);
        pet.show();
        if (desktop != null) {
            petWindow = desktop.ownWindow(PET_TITLE);
            if (petWindow != null) desktop.makePetNonActivating(petWindow);
            else LOG.warn("Native pet window not found; peeking is disabled");
        }

        makeBubble();
        stats = new StatsWindow(pet, config.city(), new StatsWindow.Actions(this::refreshReport, this::selectCity,
            this::toggleSleep, this::showGroom, this::requestPeek, this::testSpeech,
            this::interactWithMenu, Platform::exit));
        pet.setOnCloseRequest(event -> Platform.exit());
        speech = new SpeechSchedule(Instant.now(), config.speechInterval());
        scheduleDecoration();
        startWorkers();
        beat = new Timeline(new KeyFrame(javafx.util.Duration.millis(250), event -> tick()));
        beat.setCycleCount(Animation.INDEFINITE);
        beat.play();
        LOG.info("PixelCat is running");
    }

    private void makeBubble() {
        bubble = new Popup();
        bubble.setAutoFix(false);
        bubble.setAutoHide(false);
        bubbleText = new Label();
        bubbleText.setWrapText(true);
        bubbleText.setPrefWidth(242);
        bubbleText.getStyleClass().add("speech");
        bubbleTail = new ImageView(new Image(Sprites.resource("ui/bubble-tail.png"), 18, 14, false, false));
        bubbleTail.setSmooth(false);
        VBox.setMargin(bubbleTail, new Insets(-2, 0, 0, 23));
        var panel = new VBox(bubbleText, bubbleTail);
        panel.setStyle("-fx-background-color: transparent;");
        panel.getStylesheets().add(Sprites.resource("pixel.css"));
        bubble.getContent().add(panel);
    }

    private void wireMouse(Scene scene) {
        scene.setOnMousePressed(event -> {
            lastPetInput = Instant.now();
            if (event.getButton() != MouseButton.PRIMARY) return;
            if (sprites.pose() == PEEK) rest();
            pressed = true;
            dragX = event.getScreenX() - pet.getX();
            dragY = event.getScreenY() - pet.getY();
        });
        scene.setOnMouseDragged(event -> {
            if (!pressed || !event.isPrimaryButtonDown()) return;
            if (!dragging) {
                wake(Instant.now());
                dragging = true;
                bubble.hide();
                sprites.play(DRAG, null);
                scene.setCursor(Cursor.CLOSED_HAND);
            }
            Rectangle2D screen = boundsAt(event.getScreenX(), event.getScreenY());
            homeX = clamp(event.getScreenX() - dragX, screen.getMinX(), screen.getMaxX() - Sprites.SIZE);
            homeY = clamp(event.getScreenY() - dragY, screen.getMinY(), screen.getMaxY() - Sprites.SIZE);
            pet.setX(homeX);
            pet.setY(homeY);
        });
        scene.setOnMouseReleased(event -> {
            lastPetInput = Instant.now();
            if (event.getButton() == MouseButton.PRIMARY) {
                pressed = false;
                if (dragging) {
                    dragging = false;
                    scene.setCursor(Cursor.OPEN_HAND);
                    rest();
                    scheduleDecoration();
                }
                wake(lastPetInput);
            }
            if (event.getButton() == MouseButton.SECONDARY) openStats();
        });
    }

    private void startWorkers() {
        if (desktop != null) {
            Activity activity = new Activity(store);
            tracking.scheduleWithFixedDelay(() -> sample(activity), 0, 750, TimeUnit.MILLISECONDS);
            try {
                MediaProbe probe = new MediaProbe();
                mediaWorker.scheduleWithFixedDelay(() -> media = probe.read(), 0, 12, TimeUnit.SECONDS);
            } catch (IOException e) { LOG.warn("Background media is unavailable", e); }
        }
        changeWeather(config.city(), false);
        tracking.scheduleWithFixedDelay(() -> Platform.runLater(() -> {
            if (stats.showing()) refreshReport();
        }), 5, 5, TimeUnit.SECONDS);
    }

    private boolean trackingFailed;
    private void sample(Activity activity) {
        try {
            var snapshot = desktop.sample();
            var playing = media.playing();
            boolean longSession = activity.record(snapshot, playing, Instant.now(), System.nanoTime());
            context = new Context(snapshot, longSession, Activity.hasMedia(snapshot.foreground(), playing));
            if (store != null && ++flushTicks >= 16) {
                flushTicks = 0;
                store.flush();
            }
            trackingFailed = false;
        } catch (SQLException | RuntimeException e) {
            if (!trackingFailed) LOG.warn("Activity sample could not be completed", e);
            trackingFailed = true;
        }
    }

    private void openStats() {
        if (sprites.pose() == PEEK) rest();
        stats.show(catBounds(), catScreen());
        if (bubble.isShowing()) positionBubble();
        refreshReport();
    }

    private void refreshReport() {
        if (closed) return;
        long version = ++reportVersion;
        int days = stats.days();
        var metric = stats.metric();
        if (store == null || desktop == null) {
            stats.render(List.of(), false, store == null ? "Хранилище статистики недоступно." : "Учёт приложений доступен на Windows.");
            return;
        }
        tracking.execute(() -> {
            List<UsageStore.Row> report;
            String error;
            try {
                report = store.report(metric, LocalDate.now(zone), days);
                error = null;
            } catch (SQLException e) {
                LOG.warn("Could not load the activity report", e);
                report = List.of();
                error = "Не удалось прочитать статистику.";
            }
            var data = report;
            var status = error;
            Platform.runLater(() -> {
                if (stats.showing() && version == reportVersion) stats.render(data, media.supported(), status);
            });
        });
    }

    private void selectCity(String raw) {
        String city = raw.strip();
        if (city.length() < 2 || city.length() > 80) {
            stats.notice("Введите название города длиной от 2 до 80 символов.");
            return;
        }
        changeWeather(city, true);
    }

    private void changeWeather(String city, boolean save) {
        if (closed || weatherLoading) return;
        Instant started = Instant.now();
        boolean forCurrentCity = city.equalsIgnoreCase(config.city());
        if (forCurrentCity) weatherRefresh.started(started);
        weatherLoading = true;
        stats.weather("Ищу погоду: " + city + "…", true);
        if (save) stats.notice("");
        network.execute(() -> {
            try {
                var result = weather.fetch(city);
                Platform.runLater(() -> {
                    if (closed) return;
                    forecast = result;
                    weatherLoading = false;
                    if (forCurrentCity) weatherRefresh.completed(Instant.now());
                    stats.weather(result.summary(), false);
                    if (save) {
                        try {
                            config.saveCity(city);
                            if (!forCurrentCity) {
                                weatherRefresh.started(started);
                                weatherRefresh.completed(Instant.now());
                            }
                            LOG.info("Weather city saved");
                        } catch (IOException e) {
                            LOG.warn("Could not save city", e);
                            stats.notice("Прогноз получен, но сохранить город не удалось.");
                        }
                    }
                });
            } catch (Weather.CityNotFoundException e) {
                Platform.runLater(() -> weatherError(e.getMessage(), forCurrentCity));
            } catch (Weather.WeatherException | RuntimeException e) {
                LOG.warn("Weather lookup failed", e);
                Platform.runLater(() -> weatherError("Погода недоступна. Можно повторить запрос.", forCurrentCity));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void weatherError(String message, boolean forCurrentCity) {
        if (closed) return;
        weatherLoading = false;
        if (forCurrentCity) weatherRefresh.completed(Instant.now());
        var last = freshForecast();
        stats.weather(last == null ? "Прогноз недоступен" : last.summary() + " (кэш)", false);
        stats.notice(message);
    }

    private Weather.Forecast freshForecast() {
        return forecast != null && Duration.between(forecast.fetchedAt(), Instant.now()).toMillis() <= FORECAST_MAX_AGE
            ? forecast : null;
    }

    private void tick() {
        var now = Instant.now();
        // Poll on schedule even if the cat is asleep. On wake, a pending phrase may need a fresh check.
        if (!weatherLoading && weatherRefresh.due(now)) changeWeather(config.city(), false);
        var snapshot = context;
        var window = snapshot.desktop.window();
        boolean full = window != null && window.fullscreen() && onSameScreen(window);
        if (full != fullscreen) {
            fullscreen = full;
            sprites.view().setOpacity(full ? 0 : 1);
        }
        boolean sleeping = shouldSleep(snapshot, now);
        if (sprites.pose() == PEEK && (window == null || full || !window.equals(peekTarget)
            || !desktop.isForeground(peekTarget))) rest();
        if (dragging || pressed) return;
        if (sleeping) {
            if (sprites.pose() != SLEEP) sleepNow();
            return;
        }
        if (sprites.pose() == SLEEP) {
            rest();
            scheduleDecoration();
        }
        if (sprites.pose() == TALK && (full || !now.isBefore(speechEnd))) rest();
        boolean awakeAndAvailable = !full && snapshot.desktop.desktopAvailable() && sprites.pose() == SIT;
        if (!peekRequestedUntil.equals(Instant.EPOCH)) {
            if (now.isBefore(peekRequestedUntil)) {
                if (awakeAndAvailable && peek(window)) {
                    peekRequestedUntil = Instant.EPOCH;
                    stats.notice("");
                }
                return;
            }
            peekRequestedUntil = Instant.EPOCH;
            stats.notice("Не нашлось подходящего окна. Можно попробовать ещё раз.");
        }
        if (speech.ready(now, awakeAndAvailable)) {
            if (weatherLoading) return;
            if (!weatherRefresh.recentlyChecked(now)) {
                changeWeather(config.city(), false);
                return;
            }
            say(snapshot);
            speech.shown(now);
        } else if (awakeAndAvailable && !now.isBefore(nextAction)) {
            var random = ThreadLocalRandom.current();
            switch (CatBehavior.chooseIdleAction(random.nextInt(100))) {
                case NAP -> {
                    if (nightWake.active(now)) groom();
                    else {
                        napEnds = now.plusSeconds(random.nextLong(18, 46));
                        sleepNow();
                    }
                }
                case GROOM -> groom();
                case PEEK -> {
                    if (stats.showing() || !peek(window)) groom();
                }
            }
            scheduleDecoration();
        }
    }

    private boolean nighttime(Instant now) {
        return CatBehavior.nighttime(testHour < 0 ? now.atZone(zone).toLocalTime() : LocalTime.of(testHour, 0));
    }

    private boolean shouldSleep(Context snapshot, Instant now) {
        // Local clicks count immediately, without waiting for the next Win32 idle sample.
        long idleMillis = Math.min(snapshot.desktop.idleMillis(), Duration.between(lastPetInput, now).toMillis());
        return CatBehavior.sleeping(nighttime(now), nightWake.active(now), manualSleep, napEnds, now, idleMillis);
    }

    private void sleepNow() {
        peekRequestedUntil = Instant.EPOCH;
        rest();
        sprites.play(SLEEP, null);
    }

    private void interactWithMenu() {
        var now = Instant.now();
        if (nighttime(now) || nightWake.active(now)) wake(now);
    }

    private void wake(Instant now) {
        if (nighttime(now) || nightWake.active(now)) nightWake.restart(now);
        lastPetInput = now;
        manualSleep = false;
        napEnds = Instant.EPOCH;
        if (sprites.pose() == SLEEP) {
            rest();
            scheduleDecoration();
        }
    }

    private boolean onSameScreen(WindowsDesktop.Window window) {
        // Use the physical HWND center: no mixing JavaFX logical units with Win32 pixels on high-DPI screens.
        return petWindow == null || desktop.onMonitor(petWindow, window.monitor());
    }

    private void say(Context snapshot) {
        bubbleText.setText(Weather.phrase(sprites.phrases(), freshForecast(), snapshot.longSession, snapshot.media));
        sprites.play(TALK, null);
        bubble.show(pet);
        positionBubble();
        speechEnd = Instant.now().plusSeconds(8);
    }

    private Rectangle2D catBounds() { return new Rectangle2D(homeX, homeY, Sprites.SIZE, Sprites.SIZE); }
    private Rectangle2D catScreen() { return boundsAt(homeX + Sprites.SIZE / 2.0, homeY + Sprites.SIZE / 2.0); }

    private void positionBubble() {
        var spot = OverlayPlacement.speech(catBounds(), catScreen(), stats.bounds(), bubble.getWidth(), bubble.getHeight());
        bubble.setX(spot.getMinX());
        bubble.setY(spot.getMinY());
        double tailX = homeX + Sprites.SIZE / 2.0 - spot.getMinX() - 9;
        VBox.setMargin(bubbleTail, new Insets(-2, 0, 0, clamp(tailX, 14, spot.getWidth() - 32)));
    }

    private void testSpeech() {
        var now = Instant.now();
        var snapshot = context;
        if (sprites.pose() == SLEEP || shouldSleep(snapshot, now)) {
            stats.notice(nighttime(now) ? "С 00:00 до 06:00 кошка спит." : "Кошка спит. Сначала разбуди её.");
            return;
        }
        if (fullscreen || dragging) return;
        rest();
        stats.notice("");
        say(snapshot);
    }

    private void toggleSleep() {
        var now = Instant.now();
        if (sprites.pose() == SLEEP || shouldSleep(context, now)) {
            wake(now);
        } else {
            nightWake.cancel();
            lastPetInput = now;
            manualSleep = !nighttime(now);
            napEnds = Instant.EPOCH;
            sleepNow();
        }
        stats.notice("");
        scheduleDecoration();
    }

    private void showGroom() {
        var now = Instant.now();
        if (sprites.pose() == SLEEP || shouldSleep(context, now)) {
            stats.notice("Кошка спит. Сначала разбуди её кнопкой «Сон / подъём».");
            return;
        }
        if (dragging) return;
        rest();
        stats.notice("");
        groom();
        scheduleDecoration();
    }

    private void groom() { sprites.play(GROOM, this::rest); }

    private void requestPeek() {
        if (petWindow == null) { stats.notice("Выглядывание доступно только на Windows."); return; }
        if (sprites.pose() == SLEEP || shouldSleep(context, Instant.now())) { stats.notice("Кошка сейчас спит."); return; }
        rest();
        peekRequestedUntil = Instant.now().plusSeconds(10);
        stats.notice("Щёлкни по обычному окну на этом мониторе в течение 10 секунд.");
    }

    private boolean peek(WindowsDesktop.Window window) {
        if (petWindow == null || window == null || !window.peekable() || !desktop.canDock(petWindow, window))
            return false;
        sprites.play(PEEK, this::rest);
        if (!desktop.dockPeek(petWindow, window)) { rest(); return false; }
        peekTarget = window;
        scheduleDecoration();
        return true;
    }

    private void rest() {
        if (sprites.pose() == PEEK) {
            pet.setX(homeX);
            pet.setY(homeY);
            peekTarget = null;
        }
        bubble.hide();
        sprites.play(SIT, null);
    }

    private void scheduleDecoration() {
        nextAction = Instant.now().plusSeconds(ThreadLocalRandom.current().nextLong(35, 91));
    }

    private static Rectangle2D boundsAt(double x, double y) {
        return Screen.getScreensForRectangle(x, y, 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
    }
    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(value, max));
    }
    private static ScheduledExecutorService worker(String name) {
        return Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    @Override public void stop() {
        closed = true;
        if (beat != null) beat.stop();
        if (sprites != null) sprites.stop();
        if (bubble != null) bubble.hide();
        tracking.shutdownNow();
        network.shutdownNow();
        mediaWorker.shutdownNow();
        if (store != null) {
            try {
                tracking.awaitTermination(1500, TimeUnit.MILLISECONDS);
                store.close();
            } catch (SQLException e) {
                LOG.error("Could not save activity on exit", e);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        LOG.info("PixelCat stopped");
    }
}
