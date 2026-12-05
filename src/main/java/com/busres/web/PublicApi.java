package com.busres.web;

import com.busres.config.AppConfig;
import com.busres.model.BookingDetails;
import com.busres.model.BookingRequest;
import com.busres.service.BookingService;
import com.busres.service.ScheduleService;
import com.busres.service.TicketRenderer;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Endpoints used by passengers. */
final class PublicApi {
    record CancelBody(String email, List<Integer> seats) {
    }

    record LookupBody(String email, String phone) {
    }

    private PublicApi() {
    }

    static void register(Router router, AppConfig config, Clock clock, ScheduleService schedules,
                         BookingService bookings, TicketRenderer renderer) {
        router.get("/api/config", r -> Map.of(
                "currency", config.currency(),
                "maxSeats", config.maxSeats(),
                "taxPercent", config.taxPercent(),
                "today", LocalDate.now(clock).toString()));
        router.get("/api/cities", r -> schedules.cities());
        router.get("/api/trips", r -> schedules.search(r.param("from"), r.param("to"), r.dateParam("date")));
        router.get("/api/trips/(\\d+)", r -> schedules.seatMap(r.pathId(1)));

        router.post("/api/bookings", r -> bookings.book(r.body(BookingRequest.class)));
        // POST so that email and phone stay out of URLs.
        router.post("/api/my-bookings", r -> {
            LookupBody body = r.body(LookupBody.class);
            return bookings.findByContact(body.email(), body.phone());
        });
        router.get("/api/bookings/([A-Za-z0-9-]+)", r -> bookings.find(r.pathText(1), r.param("email")));
        router.get("/api/bookings/([A-Za-z0-9-]+)/ticket\\.txt", r -> {
            BookingDetails details = bookings.find(r.pathText(1), r.param("email"));
            return new FileResponse("text/plain; charset=utf-8", details.booking().ticketId() + ".txt",
                    renderer.text(details).getBytes(StandardCharsets.UTF_8));
        });
        router.get("/api/bookings/([A-Za-z0-9-]+)/ticket\\.pdf", r -> {
            BookingDetails details = bookings.find(r.pathText(1), r.param("email"));
            return new FileResponse("application/pdf", details.booking().ticketId() + ".pdf", renderer.pdf(details));
        });
        router.get("/api/bookings/([A-Za-z0-9-]+)/refund-quote",
                r -> bookings.quote(r.pathText(1), r.param("email"), r.intListParam("seats")));
        router.post("/api/bookings/([A-Za-z0-9-]+)/cancel", r -> {
            CancelBody body = r.body(CancelBody.class);
            return bookings.cancel(r.pathText(1), body.email(), body.seats());
        });
    }
}
