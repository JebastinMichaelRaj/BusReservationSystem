package com.busres.model;

public record Route(long id, String source, String destination, int distanceKm, int durationMinutes) {
}
