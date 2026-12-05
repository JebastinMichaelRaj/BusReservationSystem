package com.busres.service;

import com.busres.model.Trip;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Pure conflict detection between a proposed trip and the other trips of the same bus. */
public final class ScheduleRules {
    private final int turnaroundMinutes;
    private final int repositionMinutes;

    public ScheduleRules(int turnaroundMinutes, int repositionMinutes) {
        this.turnaroundMinutes = turnaroundMinutes;
        this.repositionMinutes = Math.max(repositionMinutes, turnaroundMinutes);
    }

    public int windowMinutes() {
        return repositionMinutes;
    }

    /** Returns a human readable reason if the proposed trip clashes with any existing one. */
    public Optional<String> findConflict(String source, String destination, LocalDateTime departure,
                                         LocalDateTime arrival, List<Trip> sameBusTrips) {
        for (Trip other : sameBusTrips) {
            boolean overlaps = departure.isBefore(other.arrivalTime()) && other.departureTime().isBefore(arrival);
            if (overlaps) {
                return Optional.of("Bus is already running trip #" + other.id() + " during that time");
            }
            boolean otherIsEarlier = !other.arrivalTime().isAfter(departure);
            LocalDateTime free = otherIsEarlier ? other.arrivalTime() : arrival;
            LocalDateTime next = otherIsEarlier ? departure : other.departureTime();
            boolean samePlace = otherIsEarlier
                    ? other.destination().equalsIgnoreCase(source)
                    : destination.equalsIgnoreCase(other.source());
            // A bus finishing elsewhere needs extra time to drive empty to its next starting point.
            int needed = samePlace ? turnaroundMinutes : repositionMinutes;
            if (free.plusMinutes(needed).isAfter(next)) {
                return Optional.of("Needs at least " + needed + " minutes between this and trip #" + other.id()
                        + (samePlace ? " (turnaround)" : " (bus must be repositioned to another city)"));
            }
        }
        return Optional.empty();
    }
}
