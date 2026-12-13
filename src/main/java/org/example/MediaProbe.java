package org.example;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class MediaProbe {
    private static final Logger LOG = LoggerFactory.getLogger(MediaProbe.class);
    record State(boolean supported, Set<String> playing) {}
    private final String command;
    private boolean failed;

    MediaProbe() throws IOException {
        try (var script = MediaProbe.class.getResourceAsStream("/pixelcat/media.ps1")) {
            if (script == null) throw new IOException("Media probe script missing");
            command = Base64.getEncoder().encodeToString(new String(script.readAllBytes(), StandardCharsets.UTF_8)
                .getBytes(StandardCharsets.UTF_16LE));
        }
    }

    State read() {
        Process process = null;
        try {
            Path powershell = Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"),
                "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            process = new ProcessBuilder(powershell.toString(), "-NoLogo", "-NoProfile", "-NonInteractive",
                "-EncodedCommand", command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(7, TimeUnit.SECONDS)) throw new IOException("Media session query timed out");
            if (process.exitValue() != 0) throw new IOException("Media session query exited " + process.exitValue());
            Set<String> playing = new HashSet<>();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            output.lines().map(WindowsDesktop::mediaLabel).filter(s -> s != null).forEach(playing::add);
            failed = false;
            return new State(true, Set.copyOf(playing));
        } catch (IOException e) {
            if (!failed) LOG.warn("Background media is unavailable", e);
            failed = true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
        return new State(false, Set.of());
    }
}
