package com.busres.service;

import com.busres.exception.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RefundPolicyTest {
    private final RefundPolicy policy = new RefundPolicy();
    private final LocalDateTime departure = LocalDateTime.of(2030, 1, 10, 12, 0);

    private int percentAt(int hoursBefore, int extraMinutes) {
        return policy.refundPercent(departure.minusHours(hoursBefore).minusMinutes(extraMinutes), departure);
    }

    @Test
    void percentFollowsTheTiersIncludingBoundaries() {
        assertEquals(90, percentAt(48, 0));
        assertEquals(75, percentAt(48, -1));
        assertEquals(75, percentAt(24, 0));
        assertEquals(50, percentAt(24, -1));
        assertEquals(50, percentAt(6, 0));
        assertEquals(25, percentAt(6, -1));
        assertEquals(25, percentAt(2, 0));
    }

    @Test
    void refusesCancellationInsideTwoHoursAndAfterDeparture() {
        assertThrows(ApiException.class, () -> percentAt(2, -1));
        assertThrows(ApiException.class, () -> percentAt(-1, 0));
    }

    @Test
    void roundsHalfUpToTwoDecimals() {
        assertEquals(new BigDecimal("614.25"), policy.refund(new BigDecimal("682.50"), 90));
        assertEquals(new BigDecimal("0.26"), policy.refund(new BigDecimal("1.02"), 25));
    }
}
