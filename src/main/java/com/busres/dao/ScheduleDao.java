package com.busres.dao;

import com.busres.model.BusType;
import com.busres.model.ScheduleStatus;
import com.busres.model.Trip;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public final class ScheduleDao {
    private static final String SELECT = """
            SELECT s.id, s.bus_id, b.name AS bus_name, b.registration_no, b.bus_type, b.total_seats,
                   s.route_id, r.source, r.destination, s.departure_time, s.arrival_time, s.fare, s.status,
                   (SELECT COUNT(*) FROM booking_seats bs
                     WHERE bs.schedule_id = s.id AND bs.status = 'BOOKED') AS booked_seats
              FROM schedules s
              JOIN buses b ON b.id = s.bus_id
              JOIN routes r ON r.id = s.route_id
            """;

    /** Locks only the schedule row. Booking, cancellation and trip changes all take this lock. */
    public boolean lock(Connection c, long scheduleId) throws SQLException {
        return Sql.one(c, "SELECT id FROM schedules WHERE id = ? FOR UPDATE", row -> true, scheduleId).isPresent();
    }

    public Optional<Trip> findById(Connection c, long id) throws SQLException {
        return Sql.one(c, SELECT + " WHERE s.id = ?", ScheduleDao::map, id);
    }

    /** Active trips on a route departing in [from, to). */
    public List<Trip> search(Connection c, String source, String destination,
                             LocalDateTime from, LocalDateTime to) throws SQLException {
        return Sql.list(c, SELECT + """
                 WHERE s.status = 'SCHEDULED' AND r.source = ? AND r.destination = ?
                   AND s.departure_time >= ? AND s.departure_time < ?
                 ORDER BY s.departure_time
                """, ScheduleDao::map, source, destination, from, to);
    }

    public List<Trip> findBetween(Connection c, LocalDateTime from, LocalDateTime to) throws SQLException {
        return Sql.list(c, SELECT + " WHERE s.departure_time >= ? AND s.departure_time < ? ORDER BY s.departure_time",
                ScheduleDao::map, from, to);
    }

    /** Active trips of one bus that come close enough to [from, to] to matter for conflict checks. */
    public List<Trip> findForBusNear(Connection c, long busId, LocalDateTime from, LocalDateTime to,
                                     long excludeId) throws SQLException {
        return Sql.list(c, SELECT + """
                 WHERE s.bus_id = ? AND s.status = 'SCHEDULED' AND s.id <> ?
                   AND s.arrival_time > ? AND s.departure_time < ?
                """, ScheduleDao::map, busId, excludeId, from, to);
    }

    public long insert(Connection c, long busId, long routeId, LocalDateTime departure, LocalDateTime arrival,
                       BigDecimal fare) throws SQLException {
        return Sql.insert(c,
                "INSERT INTO schedules (bus_id, route_id, departure_time, arrival_time, fare) VALUES (?,?,?,?,?)",
                busId, routeId, departure, arrival, fare);
    }

    public void update(Connection c, long id, long busId, long routeId, LocalDateTime departure,
                       LocalDateTime arrival, BigDecimal fare) throws SQLException {
        Sql.update(c, "UPDATE schedules SET bus_id=?, route_id=?, departure_time=?, arrival_time=?, fare=? WHERE id=?",
                busId, routeId, departure, arrival, fare, id);
    }

    public void markCancelled(Connection c, long id) throws SQLException {
        Sql.update(c, "UPDATE schedules SET status = 'CANCELLED' WHERE id = ?", id);
    }

    private static Trip map(ResultSet r) throws SQLException {
        return new Trip(r.getLong("id"), r.getLong("bus_id"), r.getString("bus_name"),
                r.getString("registration_no"), BusType.valueOf(r.getString("bus_type")), r.getInt("total_seats"),
                r.getLong("route_id"), r.getString("source"), r.getString("destination"),
                r.getObject("departure_time", LocalDateTime.class),
                r.getObject("arrival_time", LocalDateTime.class),
                r.getBigDecimal("fare"), ScheduleStatus.valueOf(r.getString("status")), r.getInt("booked_seats"));
    }
}
