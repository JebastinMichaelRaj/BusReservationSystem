package com.busres.integration;

import com.busres.exception.ApiException;
import com.busres.exception.DataAccessException;
import com.busres.model.BookingDetails;
import com.busres.model.BookingRequest;
import com.busres.model.BookingStatus;
import com.busres.model.Gender;
import com.busres.model.PassengerRequest;
import com.busres.model.RefundQuote;
import com.busres.model.SeatStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookingIntegrationTest extends IntegrationSupport {
    private static final String EMAIL = "rider@example.com";

    private static BookingRequest request(long scheduleId, Integer... seats) {
        List<PassengerRequest> passengers = Arrays.stream(seats)
                .map(seat -> new PassengerRequest(seat, "Test Rider", 30, Gender.OTHER))
                .toList();
        return new BookingRequest(scheduleId, "Test Rider", EMAIL, "9876543210", passengers);
    }

    private List<Integer> bookedSeats(long scheduleId) {
        return scheduleService.seatMap(scheduleId).bookedSeats();
    }

    @Test
    void bookingStoresPassengersAndTaxedTotal() {
        long trip = trip(NOW.plusDays(5));
        BookingDetails booked = bookingService.book(request(trip, 3, 4));

        assertEquals(new BigDecimal("210.00"), booked.booking().totalAmount());
        assertEquals(BookingStatus.CONFIRMED, booked.booking().status());
        assertEquals(2, booked.booking().seats().size());
        assertEquals(List.of(3, 4), bookedSeats(trip));
        assertEquals(booked.booking().ticketId(),
                bookingService.find(booked.booking().ticketId(), EMAIL).booking().ticketId());
    }

    @Test
    void secondBookingOfASeatIsRejectedAndLeavesNothingBehind() {
        long trip = trip(NOW.plusDays(5));
        bookingService.book(request(trip, 5));

        ApiException error = assertThrows(ApiException.class, () -> bookingService.book(request(trip, 6, 5)));
        assertEquals(409, error.status());
        assertEquals(List.of(5), bookedSeats(trip));
    }

    @Test
    void onlyOneOfManyConcurrentRequestsGetsTheSeat() throws Exception {
        long trip = trip(NOW.plusDays(5));
        List<Boolean> results = race(20, i -> () -> succeeds(() -> bookingService.book(request(trip, 7))));

        assertEquals(1, results.stream().filter(ok -> ok).count());
        assertEquals(List.of(7), bookedSeats(trip));
    }

    @Test
    void concurrentOverlappingGroupBookingsAreAllOrNothing() throws Exception {
        long trip = trip(NOW.plusDays(5));
        // Request i wants seats i and i+1, so neighbours collide.
        List<Boolean> results = race(12, i -> () -> succeeds(() -> bookingService.book(request(trip, i + 1, i + 2))));

        long winners = results.stream().filter(ok -> ok).count();
        assertTrue(winners >= 1);
        List<Integer> seats = bookedSeats(trip);
        assertEquals(winners * 2, seats.size(), "no booking may be half saved");
        assertEquals(seats.size(), seats.stream().distinct().count());
    }

    @Test
    void uniqueIndexRejectsADuplicateLiveSeatEvenWithoutTheServiceChecks() {
        long trip = trip(NOW.plusDays(5));
        long bookingId = bookingService.book(request(trip, 9)).booking().id();

        DataAccessException error = assertThrows(DataAccessException.class, () -> database.inTransaction(c -> {
            try (PreparedStatement insert = c.prepareStatement("""
                    INSERT INTO booking_seats
                        (booking_id, schedule_id, seat_no, passenger_name, age, gender, base_fare, tax)
                    VALUES (?, ?, 9, 'Intruder', 20, 'OTHER', 1, 0)""")) {
                insert.setLong(1, bookingId);
                insert.setLong(2, trip);
                return insert.executeUpdate();
            }
        }));
        assertTrue(error.isDuplicateKey());
    }

    @Test
    void invalidRequestsAreRejected() {
        long trip = trip(NOW.plusDays(5));
        assertEquals(400, status(() -> bookingService.book(request(trip))));
        assertEquals(400, status(() -> bookingService.book(request(trip, 1, 1))));
        assertEquals(400, status(() -> bookingService.book(request(trip, 21))));
        assertEquals(400, status(() -> bookingService.book(request(trip, 1, 2, 3, 4, 5, 6, 7))));
        assertEquals(404, status(() -> bookingService.book(request(999_999, 1))));
        assertTrue(bookedSeats(trip).isEmpty());
    }

    @Test
    void bookingClosesShortlyBeforeDeparture() {
        long trip = trip(NOW.plusMinutes(15));
        assertEquals(409, status(() -> bookingService.book(request(trip, 1))));
    }

    @Test
    void partialCancellationRefundsFreesTheSeatAndAllowsRebooking() {
        long trip = trip(NOW.plusDays(5));
        String ticket = bookingService.book(request(trip, 1, 2)).booking().ticketId();

        RefundQuote quote = bookingService.quote(ticket, EMAIL, List.of(1));
        assertEquals(90, quote.refundPercent());
        assertEquals(new BigDecimal("94.50"), quote.refundAmount());
        assertEquals(List.of(1, 2), bookedSeats(trip), "a quote must not change anything");

        bookingService.cancel(ticket, EMAIL, List.of(1));
        BookingDetails after = bookingService.find(ticket, EMAIL);
        assertEquals(BookingStatus.PARTIALLY_CANCELLED, after.booking().status());
        assertEquals(new BigDecimal("94.50"), after.booking().refundAmount());
        assertEquals(SeatStatus.CANCELLED, after.booking().seats().get(0).status());
        assertEquals(List.of(2), bookedSeats(trip));

        bookingService.book(request(trip, 1));
        assertEquals(List.of(1, 2), bookedSeats(trip));

        bookingService.cancel(ticket, EMAIL, null);
        assertEquals(BookingStatus.CANCELLED, bookingService.find(ticket, EMAIL).booking().status());
        assertEquals(409, status(() -> bookingService.cancel(ticket, EMAIL, null)));
    }

    @Test
    void sameSeatCanBeCancelledAndRebookedRepeatedly() {
        long trip = trip(NOW.plusDays(5));
        for (int i = 0; i < 3; i++) {
            String ticket = bookingService.book(request(trip, 8)).booking().ticketId();
            bookingService.cancel(ticket, EMAIL, null);
        }
        assertTrue(bookedSeats(trip).isEmpty());
    }

    @Test
    void concurrentCancellationsRefundOnlyOnce() throws Exception {
        long trip = trip(NOW.plusDays(5));
        String ticket = bookingService.book(request(trip, 1)).booking().ticketId();
        List<Boolean> results = race(8, i -> () -> succeeds(() -> bookingService.cancel(ticket, EMAIL, null)));

        assertEquals(1, results.stream().filter(ok -> ok).count());
        assertEquals(new BigDecimal("94.50"), bookingService.find(ticket, EMAIL).booking().refundAmount());
    }

    @Test
    void cancellationNeedsTheRightEmailAndEnoughNotice() {
        long soon = trip(NOW.plusMinutes(90));
        String ticket = bookingService.book(request(soon, 1)).booking().ticketId();

        assertEquals(404, status(() -> bookingService.cancel(ticket, "other@example.com", null)));
        assertEquals(409, status(() -> bookingService.cancel(ticket, EMAIL, null)));
        assertEquals(List.of(1), bookedSeats(soon));
    }

    @Test
    void operatorCancellationRefundsInFullAndStopsNewBookings() {
        long trip = trip(NOW.plusHours(3));
        String ticket = bookingService.book(request(trip, 1, 2)).booking().ticketId();

        scheduleService.cancelSchedule(trip);

        BookingDetails after = bookingService.find(ticket, EMAIL);
        assertEquals(BookingStatus.CANCELLED, after.booking().status());
        assertEquals(after.booking().totalAmount(), after.booking().refundAmount());
        assertEquals(409, status(() -> bookingService.book(request(trip, 3))));
        assertEquals(409, status(() -> scheduleService.cancelSchedule(trip)));
    }

    private static int status(Runnable action) {
        return assertThrows(ApiException.class, action::run).status();
    }

    /** True if the action worked, false if it was refused as a conflict. Other errors fail the test. */
    private static boolean succeeds(Runnable action) {
        try {
            action.run();
            return true;
        } catch (ApiException e) {
            assertEquals(409, e.status(), e.getMessage());
            return false;
        }
    }

    private interface TaskFactory {
        Callable<Boolean> create(int index);
    }

    /** Starts all tasks at the same instant and collects their results. */
    private static List<Boolean> race(int threads, TaskFactory factory)
            throws InterruptedException, ExecutionException {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Boolean> task = factory.create(i);
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Boolean> results = new ArrayList<>();
            for (Future<Boolean> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
