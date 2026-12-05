package com.busres.integration;

import com.busres.exception.ApiException;
import com.busres.model.BookingRequest;
import com.busres.model.BusRequest;
import com.busres.model.BusType;
import com.busres.model.Gender;
import com.busres.model.PassengerRequest;
import com.busres.model.RouteRequest;
import com.busres.model.ScheduleRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScheduleIntegrationTest extends IntegrationSupport {
    private static final BigDecimal FARE = new BigDecimal("100.00");

    private ScheduleRequest request(long route, LocalDateTime departure) {
        return new ScheduleRequest(busId, route, departure, null, FARE);
    }

    private static int status(Runnable action) {
        return assertThrows(ApiException.class, action::run).status();
    }

    @Test
    void rejectsOverlappingAndImpossibleTimings() {
        LocalDateTime departure = NOW.plusDays(2);
        trip(departure);
        assertEquals(409, status(() -> trip(departure.plusHours(1))));
        scheduleService.createSchedule(request(returnRouteId, departure.plusHours(5)));

        assertEquals(400, status(() -> trip(NOW.minusHours(1))));
        assertEquals(400, status(() -> trip(NOW.plusDays(181))));
        assertEquals(400, status(() -> scheduleService.createSchedule(new ScheduleRequest(
                busId, outboundRouteId, NOW.plusDays(9), NOW.plusDays(9).minusHours(1), FARE))));
        assertEquals(400, status(() -> scheduleService.createSchedule(new ScheduleRequest(
                busId, outboundRouteId, NOW.plusDays(9), NOW.plusDays(9).plusHours(1), FARE))));
    }

    @Test
    void concurrentOverlappingSchedulesCreateOnlyOne() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    try {
                        trip(NOW.plusDays(3));
                        return true;
                    } catch (ApiException e) {
                        return false;
                    }
                }));
            }
            int created = 0;
            for (Future<Boolean> future : futures) {
                created += future.get() ? 1 : 0;
            }
            assertEquals(1, created);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsDuplicatesAndUnsafeRemovals() {
        assertEquals(409, status(() -> scheduleService.addBus(
                new BusRequest("test-0001", "Copy", BusType.SEATER, 30))));
        assertEquals(409, status(() -> scheduleService.addRoute(new RouteRequest("alpha", "BETA", 1, 60))));
        assertEquals(400, status(() -> scheduleService.addRoute(new RouteRequest("Alpha", "alpha", 1, 60))));
        trip(NOW.plusDays(2));
        assertEquals(409, status(() -> scheduleService.setBusActive(busId, false)));
        assertEquals(409, status(() -> scheduleService.deleteRoute(outboundRouteId)));
        scheduleService.deleteRoute(returnRouteId);
    }

    @Test
    void bookedTripAllowsFareChangeButNotANewTime() {
        LocalDateTime departure = NOW.plusDays(2);
        long id = trip(departure);
        scheduleService.updateSchedule(id, request(outboundRouteId, departure.plusHours(1)));
        bookingService.book(new BookingRequest(id, "Test Rider", "rider@example.com", "9876543210",
                List.of(new PassengerRequest(1, "Test Rider", 30, Gender.OTHER))));

        assertEquals(409, status(() ->
                scheduleService.updateSchedule(id, request(outboundRouteId, departure.plusHours(2)))));
        scheduleService.updateSchedule(id, new ScheduleRequest(
                busId, outboundRouteId, departure.plusHours(1), null, new BigDecimal("150.00")));
        assertEquals(new BigDecimal("150.00"), scheduleService.seatMap(id).trip().fare());
    }

    @Test
    void searchReturnsOnlyBookableTripsOnThatDate() {
        trip(NOW.plusDays(2));
        trip(NOW.plusDays(3));
        assertEquals(1, scheduleService.search("alpha", "beta", NOW.plusDays(2).toLocalDate()).size());
        assertEquals(0, scheduleService.search("Beta", "Alpha", NOW.plusDays(2).toLocalDate()).size());
        assertEquals(400, status(() ->
                scheduleService.search("Alpha", "Beta", NOW.minusDays(1).toLocalDate())));
    }
}
