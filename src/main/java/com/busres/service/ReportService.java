package com.busres.service;

import com.busres.dao.BookingDao;
import com.busres.dao.ReportDao;
import com.busres.dao.ScheduleDao;
import com.busres.db.Database;
import com.busres.exception.ApiException;
import com.busres.model.Booking;
import com.busres.model.Trip;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Read-only views for the admin dashboard. */
public final class ReportService {
    private final Database database;
    private final Clock clock;
    private final ReportDao reports = new ReportDao();
    private final BookingDao bookings = new BookingDao();
    private final ScheduleDao schedules = new ScheduleDao();

    public ReportService(Database database, Clock clock) {
        this.database = database;
        this.clock = clock;
    }

    public Map<String, Object> dashboard() {
        LocalDateTime now = LocalDateTime.now(clock);
        return database.read(c -> Map.of(
                "totals", reports.totals(c, now),
                "occupancyNext7Days", reports.occupancy(c, now, now.plusDays(7)),
                "recentBookings", bookings.findRecent(c, 10)));
    }

    public record Manifest(Trip trip, List<Booking> bookings) {
    }

    public Manifest manifest(long scheduleId) {
        return database.read(c -> new Manifest(
                schedules.findById(c, scheduleId).orElseThrow(() -> ApiException.notFound("Trip not found")),
                bookings.findBySchedule(c, scheduleId)));
    }
}
