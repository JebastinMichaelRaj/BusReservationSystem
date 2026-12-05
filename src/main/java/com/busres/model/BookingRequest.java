package com.busres.model;

import java.util.List;

public record BookingRequest(Long scheduleId, String contactName, String email, String phone,
                             List<PassengerRequest> passengers) {
}
