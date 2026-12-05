package com.busres.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record BookedSeat(long id, int seatNo, String passengerName, int age, Gender gender,
                         BigDecimal baseFare, BigDecimal tax, BigDecimal refundAmount,
                         SeatStatus status, LocalDateTime cancelledAt) {

    public BigDecimal total() {
        return baseFare.add(tax);
    }
}
