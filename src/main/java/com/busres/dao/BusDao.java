package com.busres.dao;

import com.busres.model.Bus;
import com.busres.model.BusType;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public final class BusDao {
    private static final String SELECT = "SELECT id, registration_no, name, bus_type, total_seats, active FROM buses";

    public List<Bus> findAll(Connection c) throws SQLException {
        return Sql.list(c, SELECT + " ORDER BY name", BusDao::map);
    }

    /** Locks the bus row so that schedule changes for one bus are serialised. */
    public Optional<Bus> findForUpdate(Connection c, long id) throws SQLException {
        return Sql.one(c, SELECT + " WHERE id = ? FOR UPDATE", BusDao::map, id);
    }

    public long insert(Connection c, String registrationNo, String name, BusType type, int seats) throws SQLException {
        return Sql.insert(c, "INSERT INTO buses (registration_no, name, bus_type, total_seats) VALUES (?,?,?,?)",
                registrationNo, name, type, seats);
    }

    public void setActive(Connection c, long id, boolean active) throws SQLException {
        Sql.update(c, "UPDATE buses SET active = ? WHERE id = ?", active, id);
    }

    public boolean hasUpcomingTrips(Connection c, long busId, LocalDateTime now) throws SQLException {
        return Sql.one(c, "SELECT 1 FROM schedules WHERE bus_id = ? AND status = 'SCHEDULED' AND arrival_time > ? LIMIT 1",
                row -> true, busId, now).isPresent();
    }

    private static Bus map(ResultSet r) throws SQLException {
        return new Bus(r.getLong("id"), r.getString("registration_no"), r.getString("name"),
                BusType.valueOf(r.getString("bus_type")), r.getInt("total_seats"), r.getBoolean("active"));
    }
}
