package com.busres.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record Booking(long id, String ticketId, long scheduleId, String contactName, String email, String phone,
                      BigDecimal totalAmount, BigDecimal refundAmount, BookingStatus status,
                      LocalDateTime bookedAt, List<BookedSeat> seats) {
}
