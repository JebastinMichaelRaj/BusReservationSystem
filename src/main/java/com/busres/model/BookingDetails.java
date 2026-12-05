package com.busres.model;

/** A booking together with the trip it belongs to: everything a ticket needs. */
public record BookingDetails(Booking booking, Trip trip) {
}
