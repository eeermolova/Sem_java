package org.example;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.util.Duration;

final class Sprites {
    static final int SIZE = 96;
    enum Pose { SIT, SLEEP, GROOM, PEEK, DRAG, TALK }
    private record Spec(String[] frames, int[] ms, String playback) {}
    private record Manifest(Map<String, Spec> animations, Map<String, String[]> phrases) {}
    private record Animation(Image[] images, int[] ms, boolean loop) {}
    private final Map<Pose, Animation> clips = new EnumMap<>(Pose.class);
    private final Map<String, String[]> phrases;
    private final ImageView view = new ImageView();
    private Timeline timeline;
    private Pose pose;

    Sprites() throws IOException {
        try (var reader = new InputStreamReader(
            Objects.requireNonNull(Sprites.class.getResourceAsStream("/pixelcat/cat.json")), StandardCharsets.UTF_8)) {
            Manifest manifest = new Gson().fromJson(reader, Manifest.class);
            phrases = manifest.phrases;
            for (Pose key : Pose.values()) {
                var spec = manifest.animations.get(key.name().toLowerCase(Locale.ROOT));
                if (spec.frames.length == 0 || spec.frames.length != spec.ms.length)
                    throw new IOException("Incomplete frame sequence: " + key);
                Image[] images = new Image[spec.frames.length];
                for (int i = 0; i < images.length; i++) {
                    images[i] = new Image(resource(spec.frames[i]), SIZE, SIZE, false, false);
                    if (images[i].isError()) throw new IOException("Could not load sprite: " + spec.frames[i], images[i].getException());
                }
                clips.put(key, new Animation(images, spec.ms, "loop".equals(spec.playback)));
            }
        }
        view.setSmooth(false);
    }

    static String resource(String relative) {
        return Objects.requireNonNull(Sprites.class.getResource("/pixelcat/" + relative), relative).toExternalForm();
    }
    ImageView view() { return view; }
    Pose pose() { return pose; }
    Map<String, String[]> phrases() { return phrases; }

    void play(Pose next, Runnable finished) {
        stop();
        pose = next;
        Animation clip = clips.get(next);
        view.setImage(clip.images[0]);
        timeline = new Timeline(new KeyFrame(Duration.ZERO, event -> view.setImage(clip.images[0])));
        int elapsed = 0;
        for (int i = 1; i < clip.images.length; i++) {
            elapsed += clip.ms[i-1];
            Image image = clip.images[i];
            timeline.getKeyFrames().add(new KeyFrame(Duration.millis(elapsed), event -> view.setImage(image)));
        }
        elapsed += clip.ms[clip.ms.length-1];
        timeline.getKeyFrames().add(new KeyFrame(Duration.millis(elapsed)));
        timeline.setCycleCount(clip.loop ? Timeline.INDEFINITE : 1);
        if (finished != null) timeline.setOnFinished(event -> finished.run());
        timeline.play();
    }

    void stop() { if (timeline != null) timeline.stop(); }
}
