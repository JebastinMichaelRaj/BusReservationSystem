package com.busres.web;

import com.busres.config.AppConfig;
import com.busres.db.Database;
import com.busres.exception.ApiException;
import com.busres.service.BookingService;
import com.busres.service.ReportService;
import com.busres.service.ScheduleService;
import com.busres.service.TicketRenderer;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The JDK's built-in HTTP server: serves the single page UI and the JSON API. */
public final class WebServer {
    private static final Logger LOG = LoggerFactory.getLogger(WebServer.class);
    private static final Map<String, String> STATIC_FILES = Map.of(
            "/", "index.html",
            "/index.html", "index.html",
            "/app.js", "app.js",
            "/admin.js", "admin.js",
            "/styles.css", "styles.css");

    private final AppConfig config;
    private final HttpServer server;
    private final ExecutorService executor = Executors.newFixedThreadPool(16);
    private final Router router = new Router();
    private final ObjectMapper json = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);

    public WebServer(AppConfig config, Database database, Clock clock) throws IOException {
        this.config = config;
        ScheduleService schedules = new ScheduleService(database, config, clock);
        // Fail at startup, not on the first click, if the database or schema is missing.
        schedules.cities();
        PublicApi.register(router, config, clock, schedules, new BookingService(database, config, clock),
                new TicketRenderer(config.currency()));
        AdminApi.register(router, schedules, new ReportService(database, clock));
        server = HttpServer.create(new InetSocketAddress(config.serverHost(), config.serverPort()), 0);
        server.createContext("/", this::handle);
        server.setExecutor(executor);
    }

    public void start() {
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(1);
        executor.shutdown();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            addSecurityHeaders(exchange);
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            try {
                if (method.equals("GET") && STATIC_FILES.containsKey(path)) {
                    serveStatic(exchange, STATIC_FILES.get(path));
                    return;
                }
                Router.Match match = router.find(method, path);
                if (match == null) {
                    throw ApiException.notFound("Not found");
                }
                if (match.route().admin()) {
                    requireAdmin(exchange);
                }
                Object result = match.route().action().handle(new Request(exchange, match.matcher(), json));
                if (result instanceof FileResponse file) {
                    exchange.getResponseHeaders().set("Content-Disposition",
                            "attachment; filename=\"" + file.fileName() + "\"");
                    send(exchange, 200, file.contentType(), file.body());
                } else {
                    sendJson(exchange, 200, result);
                }
            } catch (ApiException e) {
                sendJson(exchange, e.status(), Map.of("error", e.getMessage()));
            } catch (Exception e) {
                LOG.error("{} {} failed", method, path, e);
                sendJson(exchange, 500, Map.of("error", "Something went wrong. Please try again."));
            }
        }
    }

    private void requireAdmin(HttpExchange exchange) {
        if (!config.adminEnabled()) {
            throw new ApiException(403, "Admin is disabled until admin.password is configured");
        }
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header != null && header.startsWith("Basic ")) {
            try {
                byte[] given = Base64.getDecoder().decode(header.substring(6));
                byte[] expected = (config.adminUsername() + ":" + config.adminPassword())
                        .getBytes(StandardCharsets.UTF_8);
                if (MessageDigest.isEqual(given, expected)) {
                    return;
                }
            } catch (IllegalArgumentException ignored) {
                // Not valid Base64: fall through to the 401 below.
            }
        }
        // No WWW-Authenticate header: the UI has its own login form.
        throw new ApiException(401, "Wrong or missing admin credentials");
    }

    private static void addSecurityHeaders(HttpExchange exchange) {
        var headers = exchange.getResponseHeaders();
        headers.set("Content-Security-Policy", "default-src 'self'; object-src 'none'; frame-ancestors 'none'");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set("Cache-Control", "no-store");
    }

    private void serveStatic(HttpExchange exchange, String name) throws IOException {
        try (InputStream in = WebServer.class.getResourceAsStream("/web/" + name)) {
            if (in == null) {
                throw ApiException.notFound("Not found");
            }
            String type = name.endsWith(".html") ? "text/html" : name.endsWith(".css") ? "text/css" : "text/javascript";
            send(exchange, 200, type + "; charset=utf-8", in.readAllBytes());
        }
    }

    private void sendJson(HttpExchange exchange, int status, Object value) throws IOException {
        send(exchange, status, "application/json; charset=utf-8", json.writeValueAsBytes(value));
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
