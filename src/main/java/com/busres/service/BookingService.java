package com.busres.service;

import com.busres.config.AppConfig;
import com.busres.dao.BookingDao;
import com.busres.dao.ScheduleDao;
import com.busres.db.Database;
import com.busres.exception.ApiException;
import com.busres.exception.DataAccessException;
import com.busres.model.BookedSeat;
import com.busres.model.Booking;
import com.busres.model.BookingDetails;
import com.busres.model.BookingRequest;
import com.busres.model.BookingStatus;
import com.busres.model.Gender;
import com.busres.model.PassengerRequest;
import com.busres.model.RefundQuote;
import com.busres.model.ScheduleStatus;
import com.busres.model.SeatStatus;
import com.busres.model.Trip;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Booking and cancellation.
 *
 * Double booking is prevented twice over:
 * 1. every booking first locks its schedule row (SELECT ... FOR UPDATE), so requests for one trip
 *    check and insert one at a time;
 * 2. the unique index uq_live_seat rejects a second live row for the same seat even if some other
 *    code path skipped the lock.
 */
public final class BookingService {
    private final Database database;
    private final AppConfig config;
    private final Clock clock;
    private final ScheduleDao schedules = new ScheduleDao();
    private final BookingDao bookings = new BookingDao();
    private final RefundPolicy refundPolicy = new RefundPolicy();
    private final TicketIdGenerator ticketIds = new TicketIdGenerator();

    public BookingService(Database database, AppConfig config, Clock clock) {
        this.database = database;
        this.config = config;
        this.clock = clock;
    }

    private record Passenger(int seatNo, String name, int age, Gender gender) {
    }

    public BookingDetails book(BookingRequest request) {
        Validator.required(request, "request body");
        long scheduleId = Validator.required(request.scheduleId(), "scheduleId");
        String contactName = Validator.personName(request.contactName(), "contactName");
        String email = Validator.email(request.email());
        String phone = Validator.phone(request.phone());
        List<Passenger> passengers = validatePassengers(request.passengers());

        // A random ticket id colliding is practically impossible, but retrying costs nothing.
        for (int attempt = 1; ; attempt++) {
            try {
                return database.inTransaction(c -> insertBooking(c, scheduleId, contactName, email, phone, passengers));
            } catch (DataAccessException e) {
                if (!e.isDuplicateKey()) {
                    throw e;
                }
                if (e.getMessage().contains("uq_live_seat")) {
                    throw ApiException.conflict("One of the selected seats has just been booked. Choose another.");
                }
                if (attempt >= 3) {
                    throw e;
                }
            }
        }
    }

    private BookingDetails insertBooking(Connection c, long scheduleId, String contactName, String email,
                                         String phone, List<Passenger> passengers) throws SQLException {
        Trip trip = lockTrip(c, scheduleId);
        LocalDateTime now = now();
        if (trip.status() != ScheduleStatus.SCHEDULED) {
            throw ApiException.conflict("This trip has been cancelled");
        }
        if (!now.isBefore(trip.departureTime().minusMinutes(config.bookingCloseMinutes()))) {
            throw ApiException.conflict("Booking for this trip has closed");
        }

        Set<Integer> taken = new HashSet<>(bookings.bookedSeatNumbers(c, scheduleId));
        for (Passenger p : passengers) {
            if (p.seatNo() > trip.totalSeats()) {
                throw ApiException.badRequest("Seat " + p.seatNo() + " does not exist on this bus");
            }
            if (taken.contains(p.seatNo())) {
                throw ApiException.conflict("Seat " + p.seatNo() + " is already booked");
            }
        }

        BigDecimal base = trip.fare();
        BigDecimal tax = base.multiply(config.taxPercent())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal total = base.add(tax).multiply(BigDecimal.valueOf(passengers.size()));

        String ticketId = ticketIds.next(now.toLocalDate());
        long bookingId = bookings.insertBooking(c, ticketId, scheduleId, contactName, email, phone, total, now);
        for (Passenger p : passengers) {
            bookings.insertSeat(c, bookingId, scheduleId, p.seatNo(), p.name(), p.age(), p.gender(), base, tax);
        }
        Booking saved = bookings.findByTicketId(c, ticketId).orElseThrow();
        return new BookingDetails(saved, trip(c, scheduleId));
    }

    private List<Passenger> validatePassengers(List<PassengerRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw ApiException.badRequest("Select at least one seat");
        }
        if (requests.size() > config.maxSeats()) {
            throw ApiException.badRequest("At most " + config.maxSeats() + " seats per booking");
        }
        List<Passenger> result = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (PassengerRequest r : requests) {
            Validator.required(r, "passenger");
            int seat = Validator.range(r.seatNo(), "seatNo", 1, 60);
            if (!seen.add(seat)) {
                throw ApiException.badRequest("Seat " + seat + " is listed twice");
            }
            result.add(new Passenger(seat,
                    Validator.personName(r.name(), "Passenger name (seat " + seat + ")"),
                    Validator.range(r.age(), "Age (seat " + seat + ")", 1, 120),
                    Validator.required(r.gender(), "Gender (seat " + seat + ")")));
        }
        return result;
    }

    /** Ticket lookup needs the ticket id AND the contact email used when booking. */
    public BookingDetails find(String ticketId, String email) {
        return database.read(c -> authorised(c, ticketId, email));
    }

    public List<BookingDetails> findByContact(String email, String phone) {
        String normalisedEmail = Validator.email(email);
        String normalisedPhone = Validator.phone(phone);
        return database.read(c -> {
            List<BookingDetails> result = new ArrayList<>();
            for (Booking b : bookings.findByContact(c, normalisedEmail, normalisedPhone)) {
                result.add(new BookingDetails(b, trip(c, b.scheduleId())));
            }
            return result;
        });
    }

    /** Shows what a cancellation would refund right now, without changing anything. */
    public RefundQuote quote(String ticketId, String email, List<Integer> seatNos) {
        return database.read(c -> {
            BookingDetails details = authorised(c, ticketId, email);
            return buildQuote(details.trip(), selectSeats(details.booking(), seatNos));
        });
    }

    /** Cancels the given seats, or every remaining seat when seatNos is null or empty. */
    public RefundQuote cancel(String ticketId, String email, List<Integer> seatNos) {
        return database.inTransaction(c -> {
            Booking found = authorised(c, ticketId, email).booking();
            // Same lock order as booking and trip cancellation: schedule first, then booking.
            Trip trip = lockTrip(c, found.scheduleId());
            Booking booking = bookings.findByIdForUpdate(c, found.id()).orElseThrow();
            List<BookedSeat> selected = selectSeats(booking, seatNos);
            RefundQuote quote = buildQuote(trip, selected);

            LocalDateTime now = now();
            for (BookedSeat seat : selected) {
                bookings.cancelSeat(c, seat.id(), refundPolicy.refund(seat.total(), quote.refundPercent()), now);
            }
            long live = booking.seats().stream().filter(s -> s.status() == SeatStatus.BOOKED).count();
            BookingStatus status = live == selected.size()
                    ? BookingStatus.CANCELLED : BookingStatus.PARTIALLY_CANCELLED;
            bookings.applyCancellation(c, booking.id(), quote.refundAmount(), status);
            return quote;
        });
    }

    private RefundQuote buildQuote(Trip trip, List<BookedSeat> selected) {
        if (trip.status() != ScheduleStatus.SCHEDULED) {
            throw ApiException.conflict("This trip has been cancelled by the operator");
        }
        int percent = refundPolicy.refundPercent(now(), trip.departureTime());
        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal refund = BigDecimal.ZERO;
        for (BookedSeat seat : selected) {
            paid = paid.add(seat.total());
            // Rounded per seat so the quote always equals the sum of what is stored.
            refund = refund.add(refundPolicy.refund(seat.total(), percent));
        }
        return new RefundQuote(selected.stream().map(BookedSeat::seatNo).toList(),
                paid, percent, refund, paid.subtract(refund));
    }

    private List<BookedSeat> selectSeats(Booking booking, List<Integer> seatNos) {
        List<BookedSeat> live = booking.seats().stream().filter(s -> s.status() == SeatStatus.BOOKED).toList();
        if (live.isEmpty()) {
            throw ApiException.conflict("This booking is already cancelled");
        }
        if (seatNos == null || seatNos.isEmpty()) {
            return live;
        }
        Set<Integer> wanted = new HashSet<>(seatNos);
        List<BookedSeat> selected = live.stream().filter(s -> wanted.contains(s.seatNo())).toList();
        if (selected.size() != wanted.size()) {
            throw ApiException.conflict("Some of those seats are not active on this booking");
        }
        return selected;
    }

    private BookingDetails authorised(Connection c, String ticketId, String email) throws SQLException {
        String id = Validator.text(ticketId, "ticketId", 24).toUpperCase(Locale.ROOT);
        String normalisedEmail = Validator.email(email);
        // The same message for "unknown ticket" and "wrong email" avoids confirming that a ticket exists.
        Booking booking = bookings.findByTicketId(c, id)
                .filter(b -> b.email().equalsIgnoreCase(normalisedEmail))
                .orElseThrow(() -> ApiException.notFound("No booking matches that ticket ID and email"));
        return new BookingDetails(booking, trip(c, booking.scheduleId()));
    }

    private Trip lockTrip(Connection c, long scheduleId) throws SQLException {
        if (!schedules.lock(c, scheduleId)) {
            throw ApiException.notFound("Trip not found");
        }
        return trip(c, scheduleId);
    }

    private Trip trip(Connection c, long scheduleId) throws SQLException {
        return schedules.findById(c, scheduleId).orElseThrow(() -> ApiException.notFound("Trip not found"));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).withNano(0);
    }
}
