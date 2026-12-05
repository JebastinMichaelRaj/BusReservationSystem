package com.busres.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** arrivalTime is optional; when omitted it is departureTime plus the route duration. */
public record ScheduleRequest(Long busId, Long routeId, LocalDateTime departureTime, LocalDateTime arrivalTime,
                              BigDecimal fare) {
}
