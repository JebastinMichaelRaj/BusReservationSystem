package com.busres.model;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A scheduled departure joined with its bus and route. */
public record Trip(long id, long busId, String busName, String registrationNo, BusType busType, int totalSeats,
                   long routeId, String source, String destination,
                   LocalDateTime departureTime, LocalDateTime arrivalTime,
                   BigDecimal fare, ScheduleStatus status, int bookedSeats) {

    @JsonProperty("availableSeats")
    public int availableSeats() {
        return totalSeats - bookedSeats;
    }
}
