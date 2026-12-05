package com.busres.service;

import com.busres.model.BusType;
import com.busres.model.ScheduleStatus;
import com.busres.model.Trip;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleRulesTest {
    private final ScheduleRules rules = new ScheduleRules(30, 360);
    private static final LocalDateTime DAY = LocalDateTime.of(2030, 1, 10, 0, 0);

    /** An existing trip from A to B, 08:00 to 12:00. */
    private final List<Trip> existing = List.of(new Trip(1, 1, "Bus", "REG1", BusType.SEATER, 40, 1, "A", "B",
            DAY.plusHours(8), DAY.plusHours(12), BigDecimal.TEN, ScheduleStatus.SCHEDULED, 0));

    private boolean conflicts(String from, String to, int startMinute, int endMinute) {
        return rules.findConflict(from, to, DAY.plusMinutes(startMinute), DAY.plusMinutes(endMinute), existing)
                .isPresent();
    }

    @Test
    void rejectsOverlap() {
        assertTrue(conflicts("B", "A", 11 * 60, 15 * 60));
        assertTrue(conflicts("A", "B", 7 * 60, 13 * 60));
    }

    @Test
    void requiresTurnaroundWhenContinuingFromTheSameCity() {
        assertTrue(conflicts("B", "A", 12 * 60 + 29, 16 * 60));
        assertFalse(conflicts("B", "A", 12 * 60 + 30, 16 * 60));
    }

    @Test
    void requiresRepositioningTimeWhenTheCityDiffers() {
        assertTrue(conflicts("C", "D", 17 * 60, 20 * 60));
        assertFalse(conflicts("C", "D", 18 * 60, 20 * 60));
    }

    @Test
    void checksTheGapBeforeALaterTripToo() {
        assertTrue(conflicts("B", "A", 4 * 60, 7 * 60 + 45));   // ends at A but only 15 minutes before
        assertFalse(conflicts("B", "A", 3 * 60, 7 * 60 + 30));
        assertTrue(conflicts("A", "C", 1 * 60, 5 * 60));        // ends at C, existing trip starts at A
    }
}
