package com.busres.dao;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Aggregate queries for the admin dashboard. */
public final class ReportDao {

    public Map<String, Object> totals(Connection c, LocalDateTime now) throws SQLException {
        return Sql.one(c, """
                SELECT (SELECT COUNT(*) FROM bookings) AS totalBookings,
                       (SELECT COUNT(*) FROM booking_seats WHERE status = 'BOOKED') AS activeSeats,
                       (SELECT COALESCE(SUM(total_amount), 0) FROM bookings) AS grossSales,
                       (SELECT COALESCE(SUM(refund_amount), 0) FROM bookings) AS refunds,
                       (SELECT COALESCE(SUM(total_amount - refund_amount), 0) FROM bookings) AS netRevenue,
                       (SELECT COUNT(*) FROM schedules WHERE status = 'SCHEDULED' AND departure_time > ?) AS upcomingTrips
                """, ReportDao::asMap, now).orElseThrow();
    }

    public List<Map<String, Object>> occupancy(Connection c, LocalDateTime from, LocalDateTime to) throws SQLException {
        return Sql.list(c, """
                SELECT CONCAT(r.source, ' - ', r.destination) AS route,
                       COUNT(*) AS trips,
                       SUM(b.total_seats) AS capacity,
                       SUM((SELECT COUNT(*) FROM booking_seats bs
                             WHERE bs.schedule_id = s.id AND bs.status = 'BOOKED')) AS booked
                  FROM schedules s
                  JOIN routes r ON r.id = s.route_id
                  JOIN buses b ON b.id = s.bus_id
                 WHERE s.status = 'SCHEDULED' AND s.departure_time >= ? AND s.departure_time < ?
                 GROUP BY r.id, r.source, r.destination
                 ORDER BY booked DESC, route
                """, ReportDao::asMap, from, to);
    }

    private static Map<String, Object> asMap(ResultSet row) throws SQLException {
        ResultSetMetaData meta = row.getMetaData();
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            map.put(meta.getColumnLabel(i), row.getObject(i));
        }
        return map;
    }
}
