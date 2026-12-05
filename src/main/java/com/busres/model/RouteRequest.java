package com.busres.model;

public record RouteRequest(String source, String destination, Integer distanceKm, Integer durationMinutes) {
}
