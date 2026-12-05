package com.busres.dao;

import com.busres.model.Route;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public final class RouteDao {
    private static final String SELECT = "SELECT id, source, destination, distance_km, duration_minutes FROM routes";

    public List<Route> findAll(Connection c) throws SQLException {
        return Sql.list(c, SELECT + " ORDER BY source, destination", RouteDao::map);
    }

    public Optional<Route> findById(Connection c, long id) throws SQLException {
        return Sql.one(c, SELECT + " WHERE id = ?", RouteDao::map, id);
    }

    public long insert(Connection c, String source, String destination, int km, int minutes) throws SQLException {
        return Sql.insert(c, "INSERT INTO routes (source, destination, distance_km, duration_minutes) VALUES (?,?,?,?)",
                source, destination, km, minutes);
    }

    public boolean isUsed(Connection c, long id) throws SQLException {
        return Sql.one(c, "SELECT 1 FROM schedules WHERE route_id = ? LIMIT 1", row -> true, id).isPresent();
    }

    public int delete(Connection c, long id) throws SQLException {
        return Sql.update(c, "DELETE FROM routes WHERE id = ?", id);
    }

    public List<String> cities(Connection c) throws SQLException {
        return Sql.list(c, "SELECT source AS city FROM routes UNION SELECT destination FROM routes ORDER BY city",
                row -> row.getString(1));
    }

    private static Route map(ResultSet r) throws SQLException {
        return new Route(r.getLong("id"), r.getString("source"), r.getString("destination"),
                r.getInt("distance_km"), r.getInt("duration_minutes"));
    }
}
