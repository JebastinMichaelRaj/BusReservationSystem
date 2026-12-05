package com.busres.model;

public record BusRequest(String registrationNo, String name, BusType type, Integer totalSeats) {
}
