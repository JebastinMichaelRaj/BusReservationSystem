package com.busres.integration;

import com.busres.config.AppConfig;
import com.busres.db.Database;
import com.busres.model.BusRequest;
import com.busres.model.BusType;
import com.busres.model.RouteRequest;
import com.busres.model.ScheduleRequest;
import com.busres.service.BookingService;
import com.busres.service.ScheduleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * Runs against a real MySQL database named by BRS_TEST_DB_URL (the name must end in "_test",
 * because every table is dropped before each test). Without that variable the tests are skipped.
 */
abstract class IntegrationSupport {
    /** "Now" for every test: a fixed instant, so refund tiers are deterministic. */
    static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 10, 10, 0);

    Database database;
    AppConfig config;
    BookingService bookingService;
    ScheduleService scheduleService;
    long busId;
    long outboundRouteId;
    long returnRouteId;

    @BeforeEach
    void resetDatabase() throws IOException {
        String url = System.getenv("BRS_TEST_DB_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(),
                "Set BRS_TEST_DB_URL, BRS_TEST_DB_USER and BRS_TEST_DB_PASSWORD to run integration tests");
        String databaseName = url.split("\\?")[0];
        if (!databaseName.endsWith("_test")) {
            throw new IllegalStateException("Refusing to wipe a database whose name does not end in _test");
        }
        Properties p = new Properties();
        p.setProperty("app.timezone", "UTC");
        AppConfig base = AppConfig.from(p);
        // Built directly so that BRS_DB_* variables meant for the application cannot redirect tests.
        config = new AppConfig(url, env("BRS_TEST_DB_USER"), env("BRS_TEST_DB_PASSWORD"), 20,
                base.serverHost(), 0, "admin", "test-password", ZoneOffset.UTC, "INR",
                6, 15, new BigDecimal("5"), 30, 360, 180);
        database = new Database(config);
        runSchema();

        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        bookingService = new BookingService(database, config, clock);
        scheduleService = new ScheduleService(database, config, clock);
        busId = scheduleService.addBus(new BusRequest("TEST-0001", "Test Bus", BusType.SEATER, 20));
        outboundRouteId = scheduleService.addRoute(new RouteRequest("Alpha", "Beta", 200, 240));
        returnRouteId = scheduleService.addRoute(new RouteRequest("Beta", "Alpha", 200, 240));
    }

    @AfterEach
    void close() {
        if (database != null) {
            database.close();
        }
    }

    long trip(LocalDateTime departure) {
        return scheduleService.createSchedule(
                new ScheduleRequest(busId, outboundRouteId, departure, null, new BigDecimal("100.00")));
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value;
    }

    private void runSchema() throws IOException {
        String script = Files.readAllLines(Path.of("database", "schema.sql")).stream()
                .filter(line -> !line.trim().startsWith("--"))
                .collect(Collectors.joining("\n"));
        database.read(c -> {
            try (Statement statement = c.createStatement()) {
                for (String sql : script.split(";")) {
                    String trimmed = sql.trim();
                    // The test database comes from the URL, not from the script.
                    if (!trimmed.isEmpty() && !trimmed.startsWith("CREATE DATABASE") && !trimmed.startsWith("USE ")) {
                        statement.execute(trimmed);
                    }
                }
            }
            return null;
        });
    }
}
