package com.busres.service;

import com.busres.exception.ApiException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Passenger-initiated cancellation refunds, by time left before departure:
 * 48h or more: 90%; 24h to 48h: 75%; 6h to 24h: 50%; 2h to 6h: 25%; under 2h: not allowed.
 * Trips cancelled by the operator are refunded 100% (handled by ScheduleService).
 */
public final class RefundPolicy {

    public int refundPercent(LocalDateTime now, LocalDateTime departure) {
        Duration left = Duration.between(now, departure);
        if (left.compareTo(Duration.ofHours(48)) >= 0) {
            return 90;
        }
        if (left.compareTo(Duration.ofHours(24)) >= 0) {
            return 75;
        }
        if (left.compareTo(Duration.ofHours(6)) >= 0) {
            return 50;
        }
        if (left.compareTo(Duration.ofHours(2)) >= 0) {
            return 25;
        }
        throw ApiException.conflict("Cancellation closes 2 hours before departure");
    }

    public BigDecimal refund(BigDecimal paid, int percent) {
        return paid.multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }
}
