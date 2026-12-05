package com.busres.model;

public record Bus(long id, String registrationNo, String name, BusType type, int totalSeats, boolean active) {
}
