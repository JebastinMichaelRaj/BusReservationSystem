package com.busres.service;

import com.busres.config.AppConfig;
import com.busres.dao.BookingDao;
import com.busres.dao.BusDao;
import com.busres.dao.RouteDao;
import com.busres.dao.ScheduleDao;
import com.busres.db.Database;
import com.busres.exception.ApiException;
import com.busres.exception.DataAccessException;
import com.busres.model.BookedSeat;
import com.busres.model.Booking;
import com.busres.model.BookingStatus;
import com.busres.model.Bus;
import com.busres.model.BusRequest;
import com.busres.model.Route;
import com.busres.model.RouteRequest;
import com.busres.model.ScheduleRequest;
import com.busres.model.ScheduleStatus;
import com.busres.model.SeatStatus;
import com.busres.model.Trip;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Buses, routes, timed departures and trip search. */
public final class ScheduleService {
    private final Database database;
    private final AppConfig config;
    private final Clock clock;
    private final ScheduleRules rules;
    private final BusDao buses = new BusDao();
    private final RouteDao routes = new RouteDao();
    private final ScheduleDao schedules = new ScheduleDao();
    private final BookingDao bookings = new BookingDao();

    public ScheduleService(Database database, AppConfig config, Clock clock) {
        this.database = database;
        this.config = config;
        this.clock = clock;
        this.rules = new ScheduleRules(config.turnaroundMinutes(), config.repositionMinutes());
    }

    // ---- public search -------------------------------------------------------------------------

    public List<String> cities() {
        return database.read(routes::cities);
    }

    public List<Trip> search(String source, String destination, LocalDate date) {
        String from = Validator.text(source, "from", 60);
        String to = Validator.text(destination, "to", 60);
        Validator.required(date, "date");
        if (from.equalsIgnoreCase(to)) {
            throw ApiException.badRequest("Origin and destination must differ");
        }
        LocalDateTime now = now();
        if (date.isBefore(now.toLocalDate())) {
            throw ApiException.badRequest("Travel date cannot be in the past");
        }
        // Hide departures whose booking window has already closed.
        LocalDateTime firstBookable = now.plusMinutes(config.bookingCloseMinutes()).plusSeconds(1);
        LocalDateTime dayStart = date.atStartOfDay();
        LocalDateTime start = dayStart.isAfter(firstBookable) ? dayStart : firstBookable;
        return database.read(c -> schedules.search(c, from, to, start, date.plusDays(1).atStartOfDay()));
    }

    public record SeatMap(Trip trip, List<Integer> bookedSeats) {
    }

    public SeatMap seatMap(long scheduleId) {
        return database.read(c -> new SeatMap(trip(c, scheduleId), bookings.bookedSeatNumbers(c, scheduleId)));
    }

    // ---- buses and routes ----------------------------------------------------------------------

    public List<Bus> listBuses() {
        return database.read(buses::findAll);
    }

    public long addBus(BusRequest request) {
        Validator.required(request, "request body");
        String registration = Validator.registrationNo(request.registrationNo());
        String name = Validator.text(request.name(), "name", 80);
        Validator.required(request.type(), "type");
        int seats = Validator.range(request.totalSeats(), "totalSeats", 10, 60);
        return onDuplicate("A bus with that registration number already exists",
                () -> database.inTransaction(c -> buses.insert(c, registration, name, request.type(), seats)));
    }

    public void setBusActive(long busId, boolean active) {
        database.inTransaction(c -> {
            buses.findForUpdate(c, busId).orElseThrow(() -> ApiException.notFound("Bus not found"));
            if (!active && buses.hasUpcomingTrips(c, busId, now())) {
                throw ApiException.conflict("Cancel or reassign this bus's upcoming trips first");
            }
            buses.setActive(c, busId, active);
            return null;
        });
    }

    public List<Route> listRoutes() {
        return database.read(routes::findAll);
    }

    public long addRoute(RouteRequest request) {
        Validator.required(request, "request body");
        String source = Validator.text(request.source(), "source", 60);
        String destination = Validator.text(request.destination(), "destination", 60);
        if (source.equalsIgnoreCase(destination)) {
            throw ApiException.badRequest("Source and destination must differ");
        }
        int km = Validator.range(request.distanceKm(), "distanceKm", 1, 5000);
        int minutes = Validator.range(request.durationMinutes(), "durationMinutes", 10, 4320);
        return onDuplicate("That route already exists",
                () -> database.inTransaction(c -> routes.insert(c, source, destination, km, minutes)));
    }

    public void deleteRoute(long routeId) {
        database.inTransaction(c -> {
            if (routes.isUsed(c, routeId)) {
                throw ApiException.conflict("Route has trips (past or future) and cannot be deleted");
            }
            if (routes.delete(c, routeId) == 0) {
                throw ApiException.notFound("Route not found");
            }
            return null;
        });
    }

    // ---- schedules -----------------------------------------------------------------------------

    public List<Trip> listSchedules(LocalDate from, int days) {
        LocalDate start = from == null ? now().toLocalDate() : from;
        Validator.range(days, "days", 1, 366);
        return database.read(c -> schedules.findBetween(c, start.atStartOfDay(), start.plusDays(days).atStartOfDay()));
    }

    public long createSchedule(ScheduleRequest request) {
        validateRequired(request);
        BigDecimal fare = Validator.fare(request.fare());
        return database.inTransaction(c -> {
            LocalDateTime arrival = checkTiming(c, request, 0);
            return schedules.insert(c, request.busId(), request.routeId(), request.departureTime(), arrival, fare);
        });
    }

    /** Fare may change at any time; bus, route and times only while nobody holds a seat. */
    public void updateSchedule(long scheduleId, ScheduleRequest request) {
        validateRequired(request);
        BigDecimal fare = Validator.fare(request.fare());
        database.inTransaction(c -> {
            // Lock order: bus before schedule. Booking only ever locks the schedule, so no cycle.
            buses.findForUpdate(c, request.busId()).orElseThrow(() -> ApiException.notFound("Bus not found"));
            Trip current = lockTrip(c, scheduleId);
            requireChangeable(current);
            Route route = route(c, request.routeId());
            LocalDateTime arrival = request.arrivalTime() != null ? request.arrivalTime()
                    : request.departureTime().plusMinutes(route.durationMinutes());
            boolean moved = current.busId() != request.busId() || current.routeId() != request.routeId()
                    || !current.departureTime().equals(request.departureTime())
                    || !current.arrivalTime().equals(arrival);
            if (moved) {
                if (current.bookedSeats() > 0) {
                    throw ApiException.conflict("Trip has bookings: only the fare can change. Cancel it instead.");
                }
                checkTiming(c, request, scheduleId);
            }
            schedules.update(c, scheduleId, request.busId(), request.routeId(), request.departureTime(), arrival, fare);
            return null;
        });
    }

    /** Operator cancellation: every live seat is refunded in full. */
    public Map<String, Object> cancelSchedule(long scheduleId) {
        return database.inTransaction(c -> {
            requireChangeable(lockTrip(c, scheduleId));
            LocalDateTime now = now();
            BigDecimal total = BigDecimal.ZERO;
            int affected = 0;
            for (Booking booking : bookings.findBySchedule(c, scheduleId)) {
                BigDecimal refund = BigDecimal.ZERO;
                boolean hadLiveSeat = false;
                for (BookedSeat seat : booking.seats()) {
                    if (seat.status() == SeatStatus.BOOKED) {
                        bookings.cancelSeat(c, seat.id(), seat.total(), now);
                        refund = refund.add(seat.total());
                        hadLiveSeat = true;
                    }
                }
                if (hadLiveSeat) {
                    bookings.applyCancellation(c, booking.id(), refund, BookingStatus.CANCELLED);
                    total = total.add(refund);
                    affected++;
                }
            }
            schedules.markCancelled(c, scheduleId);
            return Map.<String, Object>of("bookingsCancelled", affected, "totalRefunded", total);
        });
    }

    private void validateRequired(ScheduleRequest request) {
        Validator.required(request, "request body");
        Validator.required(request.busId(), "busId");
        Validator.required(request.routeId(), "routeId");
        Validator.required(request.departureTime(), "departureTime");
    }

    /** Validates times and bus availability while holding the bus lock; returns the arrival time. */
    private LocalDateTime checkTiming(Connection c, ScheduleRequest request, long excludeId) throws SQLException {
        Bus bus = buses.findForUpdate(c, request.busId())
                .orElseThrow(() -> ApiException.notFound("Bus not found"));
        if (!bus.active()) {
            throw ApiException.conflict("Bus is inactive");
        }
        Route route = route(c, request.routeId());
        LocalDateTime departure = request.departureTime();
        if (!departure.isAfter(now())) {
            throw ApiException.badRequest("Departure must be in the future");
        }
        if (departure.isAfter(now().plusDays(config.maxDaysAhead()))) {
            throw ApiException.badRequest("Departure can be at most " + config.maxDaysAhead() + " days ahead");
        }
        LocalDateTime arrival = request.arrivalTime() != null ? request.arrivalTime()
                : departure.plusMinutes(route.durationMinutes());
        if (!arrival.isAfter(departure)) {
            throw ApiException.badRequest("Arrival must be after departure");
        }
        long minutes = Duration.between(departure, arrival).toMinutes();
        // Allow slower services, but reject timings that are impossibly fast or absurdly slow.
        if (minutes < route.durationMinutes() * 0.75 || minutes > route.durationMinutes() * 2L) {
            throw ApiException.badRequest("Journey time must be between 75% and 200% of the route's "
                    + route.durationMinutes() + " minutes");
        }
        List<Trip> nearby = schedules.findForBusNear(c, bus.id(),
                departure.minusMinutes(rules.windowMinutes()), arrival.plusMinutes(rules.windowMinutes()), excludeId);
        rules.findConflict(route.source(), route.destination(), departure, arrival, nearby)
                .ifPresent(reason -> {
                    throw ApiException.conflict(reason);
                });
        return arrival;
    }

    private void requireChangeable(Trip trip) {
        if (trip.status() != ScheduleStatus.SCHEDULED) {
            throw ApiException.conflict("Trip is already cancelled");
        }
        if (!trip.departureTime().isAfter(now())) {
            throw ApiException.conflict("Trip has already departed");
        }
    }

    private Route route(Connection c, long id) throws SQLException {
        return routes.findById(c, id).orElseThrow(() -> ApiException.notFound("Route not found"));
    }

    private Trip lockTrip(Connection c, long id) throws SQLException {
        if (!schedules.lock(c, id)) {
            throw ApiException.notFound("Trip not found");
        }
        return trip(c, id);
    }

    private Trip trip(Connection c, long id) throws SQLException {
        return schedules.findById(c, id).orElseThrow(() -> ApiException.notFound("Trip not found"));
    }

    private static <T> T onDuplicate(String message, Supplier<T> work) {
        try {
            return work.get();
        } catch (DataAccessException e) {
            if (e.isDuplicateKey()) {
                throw ApiException.conflict(message);
            }
            throw e;
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }
}
