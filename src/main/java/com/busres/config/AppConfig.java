package com.busres.config;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Properties;

/** Immutable application settings: properties file, overridable by BRS_* environment variables. */
public record AppConfig(
        String dbUrl, String dbUsername, String dbPassword, int dbPoolSize,
        String serverHost, int serverPort,
        String adminUsername, String adminPassword,
        ZoneId zone, String currency,
        int maxSeats, int bookingCloseMinutes, BigDecimal taxPercent,
        int turnaroundMinutes, int repositionMinutes, int maxDaysAhead) {

    public static AppConfig load(Path file) throws IOException {
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(reader);
        }
        return from(p);
    }

    public static AppConfig from(Properties p) {
        return new AppConfig(
                get(p, "db.url", "jdbc:mysql://localhost:3306/bus_reservation"),
                get(p, "db.username", "root"),
                get(p, "db.password", ""),
                number(p, "db.pool.size", 10),
                get(p, "server.host", "127.0.0.1"),
                number(p, "server.port", 8080),
                get(p, "admin.username", "admin"),
                get(p, "admin.password", "CHANGE_ME"),
                ZoneId.of(get(p, "app.timezone", "Asia/Kolkata")),
                get(p, "app.currency", "INR"),
                number(p, "booking.maxSeats", 6),
                number(p, "booking.closeMinutesBeforeDeparture", 15),
                new BigDecimal(get(p, "booking.taxPercent", "5")),
                number(p, "schedule.turnaroundMinutes", 30),
                number(p, "schedule.repositionMinutes", 360),
                number(p, "schedule.maxDaysAhead", 180));
    }

    public boolean adminEnabled() {
        return !"CHANGE_ME".equals(adminPassword) && adminPassword.length() >= 8;
    }

    private static String get(Properties p, String key, String fallback) {
        String env = System.getenv("BRS_" + key.toUpperCase(Locale.ROOT).replace('.', '_'));
        if (env != null && !env.isEmpty()) {
            return env;
        }
        return p.getProperty(key, fallback).trim();
    }

    private static int number(Properties p, String key, int fallback) {
        String value = get(p, key, Integer.toString(fallback));
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Setting " + key + " must be a whole number, got: " + value);
        }
    }
}
