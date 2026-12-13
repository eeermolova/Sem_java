package org.example;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class UsageStore implements AutoCloseable {
    private static final long MIN_REPORT_MILLIS = 60_000;

    enum Metric { ACTIVE, BACKGROUND }
    record Row(String app, long millis) {}
    private record Bucket(LocalDate day, String app, Metric metric) {}

    private final Connection db;
    private final Map<Bucket, Long> pending = new HashMap<>();
    private final ZoneId zone;

    UsageStore(Path file, ZoneId zone) throws SQLException {
        this.zone = zone;
        db = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (var sql = db.createStatement()) {
            sql.execute("PRAGMA busy_timeout=2000");
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("""
                CREATE TABLE IF NOT EXISTS daily_usage (
                  day TEXT NOT NULL, app TEXT NOT NULL, metric TEXT NOT NULL,
                  millis INTEGER NOT NULL CHECK(millis >= 0),
                  PRIMARY KEY(day, app, metric)
                )
                """);
        } catch (SQLException e) {
            try { db.close(); } catch (SQLException close) { e.addSuppressed(close); }
            throw e;
        }
    }

    synchronized void add(String app, Metric metric, Instant start, Instant end) {
        while (start.isBefore(end)) {
            LocalDate day = start.atZone(zone).toLocalDate();
            Instant midnight = day.plusDays(1).atStartOfDay(zone).toInstant();
            Instant stop = midnight.isBefore(end) ? midnight : end;
            long ms = stop.toEpochMilli() - start.toEpochMilli();
            if (ms > 0) pending.merge(new Bucket(day, app, metric), ms, Long::sum);
            start = stop;
        }
    }

    synchronized void flush() throws SQLException {
        if (pending.isEmpty()) return;
        db.setAutoCommit(false);
        try (var sql = db.prepareStatement("""
            INSERT INTO daily_usage(day, app, metric, millis) VALUES (?, ?, ?, ?)
            ON CONFLICT(day, app, metric) DO UPDATE SET millis = millis + excluded.millis
            """)) {
            for (var entry : pending.entrySet()) {
                var b = entry.getKey();
                sql.setString(1, b.day().toString());
                sql.setString(2, b.app());
                sql.setString(3, b.metric().name());
                sql.setLong(4, entry.getValue());
                sql.addBatch();
            }
            sql.executeBatch();
            db.commit();
            pending.clear();
        } catch (SQLException e) {
            try { db.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
            throw e;
        } finally {
            db.setAutoCommit(true);
        }
    }

    synchronized List<Row> report(Metric metric, LocalDate today, int days) throws SQLException {
        flush();
        try (var sql = db.prepareStatement("""
            SELECT app, SUM(millis) AS total FROM daily_usage
            WHERE metric = ? AND day BETWEEN ? AND ?
            GROUP BY app HAVING SUM(millis) >= ?
            ORDER BY total DESC, app COLLATE NOCASE LIMIT ?
            """)) {
            sql.setString(1, metric.name());
            sql.setString(2, today.minusDays(days - 1L).toString());
            sql.setString(3, today.toString());
            sql.setLong(4, MIN_REPORT_MILLIS);
            sql.setInt(5, days == 1 ? -1 : 10);
            List<Row> rows = new ArrayList<>();
            try (var result = sql.executeQuery()) {
                while (result.next()) rows.add(new Row(result.getString(1), result.getLong(2)));
            }
            return rows;
        }
    }

    @Override public synchronized void close() throws SQLException {
        try { flush(); } finally { db.close(); }
    }
}
