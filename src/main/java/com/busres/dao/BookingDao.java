package com.busres.dao;

import com.busres.model.BookedSeat;
import com.busres.model.Booking;
import com.busres.model.BookingStatus;
import com.busres.model.Gender;
import com.busres.model.SeatStatus;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class BookingDao {
    private static final String SELECT = """
            SELECT id, ticket_id, schedule_id, contact_name, email, phone, total_amount, refund_amount,
                   status, booked_at FROM bookings
            """;

    public long insertBooking(Connection c, String ticketId, long scheduleId, String contactName, String email,
                              String phone, BigDecimal total, LocalDateTime bookedAt) throws SQLException {
        return Sql.insert(c, """
                INSERT INTO bookings (ticket_id, schedule_id, contact_name, email, phone, total_amount, booked_at)
                VALUES (?,?,?,?,?,?,?)
                """, ticketId, scheduleId, contactName, email, phone, total, bookedAt);
    }

    public void insertSeat(Connection c, long bookingId, long scheduleId, int seatNo, String name, int age,
                           Gender gender, BigDecimal baseFare, BigDecimal tax) throws SQLException {
        Sql.insert(c, """
                INSERT INTO booking_seats (booking_id, schedule_id, seat_no, passenger_name, age, gender,
                                           base_fare, tax)
                VALUES (?,?,?,?,?,?,?,?)
                """, bookingId, scheduleId, seatNo, name, age, gender, baseFare, tax);
    }

    public List<Integer> bookedSeatNumbers(Connection c, long scheduleId) throws SQLException {
        return Sql.list(c, "SELECT seat_no FROM booking_seats WHERE schedule_id = ? AND status = 'BOOKED' ORDER BY seat_no",
                row -> row.getInt(1), scheduleId);
    }

    public Optional<Booking> findByTicketId(Connection c, String ticketId) throws SQLException {
        Optional<Booking> found = Sql.one(c, SELECT + " WHERE ticket_id = ?", BookingDao::map, ticketId);
        return found.isPresent() ? Optional.of(withSeats(c, found.get())) : found;
    }

    /** Re-reads a booking while holding its row lock. */
    public Optional<Booking> findByIdForUpdate(Connection c, long id) throws SQLException {
        Optional<Booking> found = Sql.one(c, SELECT + " WHERE id = ? FOR UPDATE", BookingDao::map, id);
        return found.isPresent() ? Optional.of(withSeats(c, found.get())) : found;
    }

    public List<Booking> findByContact(Connection c, String email, String phone) throws SQLException {
        return withSeats(c, Sql.list(c, SELECT + " WHERE email = ? AND phone = ? ORDER BY booked_at DESC, id DESC LIMIT 50",
                BookingDao::map, email, phone));
    }

    public List<Booking> findRecent(Connection c, int limit) throws SQLException {
        return withSeats(c, Sql.list(c, SELECT + " ORDER BY booked_at DESC, id DESC LIMIT ?", BookingDao::map, limit));
    }

    public List<Booking> findBySchedule(Connection c, long scheduleId) throws SQLException {
        return withSeats(c, Sql.list(c, SELECT + " WHERE schedule_id = ? ORDER BY id", BookingDao::map, scheduleId));
    }

    public void cancelSeat(Connection c, long seatId, BigDecimal refund, LocalDateTime when) throws SQLException {
        int changed = Sql.update(c, """
                UPDATE booking_seats SET status = 'CANCELLED', refund_amount = ?, cancelled_at = ?
                 WHERE id = ? AND status = 'BOOKED'
                """, refund, when, seatId);
        if (changed != 1) {
            throw new SQLException("Seat row " + seatId + " was not in BOOKED state");
        }
    }

    public void applyCancellation(Connection c, long bookingId, BigDecimal extraRefund, BookingStatus status)
            throws SQLException {
        Sql.update(c, "UPDATE bookings SET refund_amount = refund_amount + ?, status = ? WHERE id = ?",
                extraRefund, status, bookingId);
    }

    private List<Booking> withSeats(Connection c, List<Booking> bookings) throws SQLException {
        List<Booking> result = new ArrayList<>();
        for (Booking booking : bookings) {
            result.add(withSeats(c, booking));
        }
        return result;
    }

    private Booking withSeats(Connection c, Booking b) throws SQLException {
        List<BookedSeat> seats = Sql.list(c, """
                SELECT id, seat_no, passenger_name, age, gender, base_fare, tax, refund_amount, status, cancelled_at
                  FROM booking_seats WHERE booking_id = ? ORDER BY seat_no
                """, r -> new BookedSeat(r.getLong("id"), r.getInt("seat_no"), r.getString("passenger_name"),
                r.getInt("age"), Gender.valueOf(r.getString("gender")), r.getBigDecimal("base_fare"),
                r.getBigDecimal("tax"), r.getBigDecimal("refund_amount"), SeatStatus.valueOf(r.getString("status")),
                r.getObject("cancelled_at", LocalDateTime.class)), b.id());
        return new Booking(b.id(), b.ticketId(), b.scheduleId(), b.contactName(), b.email(), b.phone(),
                b.totalAmount(), b.refundAmount(), b.status(), b.bookedAt(), seats);
    }

    private static Booking map(ResultSet r) throws SQLException {
        return new Booking(r.getLong("id"), r.getString("ticket_id"), r.getLong("schedule_id"),
                r.getString("contact_name"), r.getString("email"), r.getString("phone"),
                r.getBigDecimal("total_amount"), r.getBigDecimal("refund_amount"),
                BookingStatus.valueOf(r.getString("status")),
                r.getObject("booked_at", LocalDateTime.class), List.of());
    }
}
