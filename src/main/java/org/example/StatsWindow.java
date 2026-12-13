package org.example;

import java.util.List;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

final class StatsWindow {
    record Actions(Runnable refresh, Consumer<String> city, Runnable sleep, Runnable groom,
                   Runnable peek, Runnable phrase, Runnable interact, Runnable exit) {}

    static final double WIDTH = 420;
    private static final int MAX_VISIBLE_ROWS = 5;
    private static final double ROW_HEIGHT = 28, ROW_SPACING = 1;
    private final Stage stage = new Stage(StageStyle.TRANSPARENT);
    private final VBox rows = new VBox(ROW_SPACING);
    private final ScrollPane scroll = new ScrollPane(rows);
    private final VBox root;
    private final Label hint = new Label(), weather = new Label(), notice = new Label();
    private final TextField city = new TextField();
    private final Button save = button("Найти");
    private final ToggleGroup period = new ToggleGroup(), mode = new ToggleGroup();
    private final ToggleButton today, active;
    private Rectangle2D catAnchor, anchorScreen;
    private boolean moved;
    private int renderedDays;
    private UsageStore.Metric renderedMetric;
    private double grabX, grabY;

    StatsWindow(Stage owner, String initialCity, Actions actions) {
        stage.initOwner(owner);
        stage.setTitle("Лапа на экране — активность");
        stage.setResizable(false);
        Label title = new Label("▪▪  Активность");
        title.getStyleClass().add("title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = button("×");
        close.setAccessibleText("Закрыть сводку");
        close.setOnAction(e -> stage.hide());
        HBox header = new HBox(8, title, spacer, close);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setOnMousePressed(e -> {
            grabX = e.getScreenX() - stage.getX();
            grabY = e.getScreenY() - stage.getY();
        });
        header.setOnMouseDragged(e -> {
            if (e.getButton() != MouseButton.PRIMARY && !e.isPrimaryButtonDown()) return;
            moved = true;
            stage.setX(e.getScreenX() - grabX);
            stage.setY(e.getScreenY() - grabY);
        });

        today = tab("Сегодня", 1, period);
        var days3 = tab("3 дня", 3, period);
        var days7 = tab("7 дней", 7, period);
        active = tab("Активное время", UsageStore.Metric.ACTIVE, mode);
        var background = tab("Медиа в фоне", UsageStore.Metric.BACKGROUND, mode);
        background.setTooltip(new Tooltip("Только распознанные сеансы Windows со статусом «Воспроизведение» вне фокуса."));
        for (var tab : List.of(today, days3, days7, active, background))
            tab.setOnAction(e -> actions.interact.run());
        today.setSelected(true);
        active.setSelected(true);
        for (ToggleGroup group : List.of(period, mode)) {
            group.selectedToggleProperty().addListener((o, old, selected) -> {
                if (selected == null && old != null) { old.setSelected(true); return; }
                if (stage.isShowing() && selected != null) actions.refresh.run();
            });
        }
        hint.getStyleClass().add("muted");
        rows.setPadding(new Insets(0, 3, 0, 0));
        scroll.getStyleClass().add("activity-list");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sizeList(0);

        weather.getStyleClass().add("weather");
        weather.setMaxWidth(Double.MAX_VALUE);
        city.setText(initialCity);
        city.setPromptText("Город для погоды");
        city.setAccessibleText("Город для погоды");
        HBox.setHgrow(city, Priority.ALWAYS);
        city.setOnAction(e -> {
            actions.interact.run();
            actions.city.accept(city.getText());
        });
        save.setOnAction(city.getOnAction());
        HBox cityRow = new HBox(6, city, save);
        Button groom = button("Умыться");
        groom.setOnAction(e -> {
            actions.interact.run();
            actions.groom.run();
        });
        Button sleep = button("Сон / подъём");
        sleep.setOnAction(e -> actions.sleep.run());
        Button peek = button("Выглянуть");
        peek.setTooltip(new Tooltip("После нажатия щёлкни по обычному окну на том же мониторе."));
        peek.setOnAction(e -> {
            actions.interact.run();
            actions.peek.run();
        });
        Button phrase = button("Пробная фраза");
        phrase.setOnAction(e -> {
            actions.interact.run();
            actions.phrase.run();
        });
        Button exit = button("Выход");
        exit.setOnAction(e -> actions.exit.run());
        notice.setWrapText(true);
        // Keep room for two lines of feedback inside the frame at any list height.
        notice.setMinHeight(Region.USE_PREF_SIZE);
        notice.setPrefHeight(36);
        notice.setMaxWidth(Double.MAX_VALUE);
        notice.setAlignment(Pos.TOP_LEFT);
        notice.getStyleClass().add("muted");

        root = new VBox(8, header, new HBox(5, today, days3, days7), new HBox(5, active, background),
            hint, scroll, weather, cityRow, new HBox(5, groom, sleep, peek), new HBox(5, phrase, exit), notice);
        root.getStyleClass().add("pixel-window");
        root.setPrefWidth(WIDTH);
        Scene scene = new Scene(root, Color.TRANSPARENT);
        scene.getStylesheets().add(Sprites.resource("pixel.css"));
        scene.setOnKeyPressed(e -> { if (e.getCode() == KeyCode.ESCAPE) stage.hide(); });
        stage.setScene(scene);
    }

    static Button button(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("pixel-button");
        return button;
    }

    private static ToggleButton tab(String text, Object value, ToggleGroup group) {
        ToggleButton b = new ToggleButton(text);
        b.getStyleClass().add("pixel-button");
        b.setUserData(value);
        b.setToggleGroup(group);
        return b;
    }

    int days() { return (int) period.getSelectedToggle().getUserData(); }
    UsageStore.Metric metric() { return (UsageStore.Metric) mode.getSelectedToggle().getUserData(); }
    boolean showing() { return stage.isShowing(); }
    Rectangle2D bounds() {
        return showing() ? new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()) : null;
    }
    void notice(String text) { notice.setText(text); }

    void show(Rectangle2D cat, Rectangle2D screen) {
        if (!stage.isShowing()) {
            rows.getChildren().setAll(placeholder("Загружаю статистику…"));
            sizeList(0);
            renderedDays = 0;
        }
        today.setSelected(true);
        active.setSelected(true);
        notice("");
        catAnchor = cat;
        anchorScreen = screen;
        moved = false;
        fitWindow();
        stage.show();
        stage.toFront();
        stage.requestFocus();
    }

    void weather(String status, boolean searching) {
        weather.setText(status);
        save.setDisable(searching);
        city.setDisable(searching);
    }

    void render(List<UsageStore.Row> report, boolean mediaSupported, String error) {
        var currentMetric = metric();
        int currentDays = days();
        boolean background = currentMetric == UsageStore.Metric.BACKGROUND;
        double previousScroll = renderedDays == currentDays && renderedMetric == currentMetric ? scroll.getVvalue() : 0;
        renderedDays = currentDays;
        renderedMetric = currentMetric;
        hint.setText((currentDays == 1 ? "Сегодня" : "Топ-10 за " + (currentDays == 3 ? "3 дня" : "7 дней"))
            + (background ? " · медиа в фоне" : " · активное время") + " · от 1 мин");
        rows.getChildren().clear();
        if (error != null || report.isEmpty()) {
            rows.getChildren().add(placeholder(error != null ? error : background && !mediaSupported
                ? "Windows пока не предоставила сведения о медиа." : "За этот период ещё нет записей от одной минуты."));
            sizeList(0);
            scroll.setVvalue(0);
            if (stage.isShowing()) fitWindow();
            return;
        }
        long highest = report.getFirst().millis();
        for (UsageStore.Row row : report) {
            Label app = new Label(row.app());
            app.setPrefWidth(145);
            app.setMinWidth(145);
            app.setTooltip(new Tooltip(row.app()));
            ProgressBar bar = new ProgressBar((double) row.millis() / highest);
            bar.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(bar, Priority.ALWAYS);
            Label time = new Label(formatTime(row.millis()));
            time.setMinWidth(85);
            time.setAlignment(Pos.CENTER_RIGHT);
            time.getStyleClass().add("time");
            HBox item = new HBox(7, app, bar, time);
            item.setAlignment(Pos.CENTER_LEFT);
            item.setMinHeight(ROW_HEIGHT);
            item.setPrefHeight(ROW_HEIGHT);
            item.setMaxHeight(ROW_HEIGHT);
            item.getStyleClass().add("stat-row");
            rows.getChildren().add(item);
        }
        sizeList(report.size());
        scroll.setVvalue(report.size() > MAX_VISIBLE_ROWS ? previousScroll : 0);
        if (stage.isShowing()) fitWindow();
    }

    private static Label placeholder(String message) {
        var text = new Label(message);
        text.setWrapText(true);
        text.getStyleClass().add("muted");
        return text;
    }

    private void sizeList(int appCount) {
        int visibleRows = Math.max(1, Math.min(MAX_VISIBLE_ROWS, appCount));
        double height = visibleRows * ROW_HEIGHT + (visibleRows - 1) * ROW_SPACING;
        scroll.setMinHeight(height);
        scroll.setPrefHeight(height);
        scroll.setMaxHeight(height);
        scroll.setVbarPolicy(appCount > MAX_VISIBLE_ROWS ? ScrollPane.ScrollBarPolicy.ALWAYS : ScrollPane.ScrollBarPolicy.NEVER);
    }

    private void fitWindow() {
        root.applyCss();
        double height = Math.ceil(root.prefHeight(WIDTH));
        if (!moved) {
            var spot = OverlayPlacement.report(catAnchor, anchorScreen, WIDTH, height);
            stage.setX(spot.getMinX());
            stage.setY(spot.getMinY());
        } else {
            var screen = Screen.getScreensForRectangle(stage.getX(), stage.getY(), 1, 1)
                .stream().findFirst().map(Screen::getVisualBounds).orElse(anchorScreen);
            stage.setX(Math.max(screen.getMinX(), Math.min(stage.getX(), screen.getMaxX() - WIDTH)));
            stage.setY(Math.max(screen.getMinY(), Math.min(stage.getY(), screen.getMaxY() - height)));
        }
        stage.setWidth(WIDTH);
        stage.setHeight(height);
    }

    static String formatTime(long ms) {
        long seconds = ms / 1_000;
        long minutes = seconds / 60;
        return minutes >= 60 ? minutes / 60 + " ч " + minutes % 60 + " мин"
            : minutes > 0 ? minutes + " мин " + seconds % 60 + " с" : Math.max(1, seconds) + " с";
    }
}
