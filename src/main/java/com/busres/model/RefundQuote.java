package com.busres.model;

import java.math.BigDecimal;
import java.util.List;

public record RefundQuote(List<Integer> seats, BigDecimal paid, int refundPercent,
                          BigDecimal refundAmount, BigDecimal cancellationCharge) {
}
