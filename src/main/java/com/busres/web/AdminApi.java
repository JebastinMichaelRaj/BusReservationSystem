package com.busres.web;

import com.busres.exception.ApiException;
import com.busres.model.BusRequest;
import com.busres.model.RouteRequest;
import com.busres.model.ScheduleRequest;
import com.busres.service.ReportService;
import com.busres.service.ScheduleService;

import java.util.Map;

/** Operator endpoints. The router enforces authentication for everything under /api/admin/. */
final class AdminApi {
    record ActiveBody(Boolean active) {
    }

    private AdminApi() {
    }

    static void register(Router router, ScheduleService schedules, ReportService reports) {
        router.get("/api/admin/dashboard", r -> reports.dashboard());

        router.get("/api/admin/buses", r -> schedules.listBuses());
        router.post("/api/admin/buses", r -> Map.of("id", schedules.addBus(r.body(BusRequest.class))));
        router.put("/api/admin/buses/(\\d+)/active", r -> {
            Boolean active = r.body(ActiveBody.class).active();
            if (active == null) {
                throw ApiException.badRequest("active is required");
            }
            schedules.setBusActive(r.pathId(1), active);
            return Map.of("ok", true);
        });

        router.get("/api/admin/routes", r -> schedules.listRoutes());
        router.post("/api/admin/routes", r -> Map.of("id", schedules.addRoute(r.body(RouteRequest.class))));
        router.delete("/api/admin/routes/(\\d+)", r -> {
            schedules.deleteRoute(r.pathId(1));
            return Map.of("ok", true);
        });

        router.get("/api/admin/schedules", r -> schedules.listSchedules(r.dateParam("from"), 7));
        router.post("/api/admin/schedules",
                r -> Map.of("id", schedules.createSchedule(r.body(ScheduleRequest.class))));
        router.put("/api/admin/schedules/(\\d+)", r -> {
            schedules.updateSchedule(r.pathId(1), r.body(ScheduleRequest.class));
            return Map.of("ok", true);
        });
        router.post("/api/admin/schedules/(\\d+)/cancel", r -> schedules.cancelSchedule(r.pathId(1)));
        router.get("/api/admin/schedules/(\\d+)/manifest", r -> reports.manifest(r.pathId(1)));
    }
}
