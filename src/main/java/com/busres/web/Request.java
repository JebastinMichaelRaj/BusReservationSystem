package com.busres.web;

import com.busres.exception.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;

/** Typed access to path variables, query string and JSON body of one request. */
final class Request {
    private static final int MAX_BODY_BYTES = 32 * 1024;

    private final HttpExchange exchange;
    private final Matcher path;
    private final ObjectMapper json;
    private final Map<String, String> query = new HashMap<>();

    Request(HttpExchange exchange, Matcher path, ObjectMapper json) {
        this.exchange = exchange;
        this.path = path;
        this.json = json;
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw != null) {
            for (String pair : raw.split("&")) {
                String[] parts = pair.split("=", 2);
                query.put(decode(parts[0]), parts.length > 1 ? decode(parts[1]) : "");
            }
        }
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Malformed query string");
        }
    }

    String pathText(int group) {
        return path.group(group);
    }

    long pathId(int group) {
        try {
            return Long.parseLong(path.group(group));
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("Invalid id");
        }
    }

    String param(String name) {
        return query.get(name);
    }

    LocalDate dateParam(String name) {
        String value = query.get(name);
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            LocalDate date = LocalDate.parse(value);
            if (date.getYear() < 2000 || date.getYear() > 2200) {
                throw ApiException.badRequest(name + " is out of range");
            }
            return date;
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest(name + " must be a date like 2026-12-31");
        }
    }

    /** Parses "1,2,3"; an absent parameter yields an empty list. */
    List<Integer> intListParam(String name) {
        List<Integer> result = new ArrayList<>();
        String value = query.get(name);
        if (value == null || value.isEmpty()) {
            return result;
        }
        try {
            for (String part : value.split(",")) {
                result.add(Integer.parseInt(part.trim()));
            }
        } catch (NumberFormatException e) {
            throw ApiException.badRequest(name + " must be a comma separated list of numbers");
        }
        return result;
    }

    /** Requiring a JSON content type also blocks cross-site HTML form posts. */
    <T> T body(Class<T> type) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("application/json")) {
            throw new ApiException(415, "Content-Type must be application/json");
        }
        byte[] bytes = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) {
            throw new ApiException(413, "Request body is too large");
        }
        try {
            T value = json.readValue(bytes, type);
            if (value == null) {
                throw ApiException.badRequest("Request body is required");
            }
            return value;
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("Invalid JSON, unknown field or wrong value type in request body");
        }
    }
}
