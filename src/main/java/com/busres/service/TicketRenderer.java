package com.busres.service;

import com.busres.model.BookedSeat;
import com.busres.model.Booking;
import com.busres.model.BookingDetails;
import com.busres.model.ScheduleStatus;
import com.busres.model.SeatStatus;
import com.busres.model.Trip;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Renders a ticket as fixed-width text, and the same text as a one-page PDF. */
public final class TicketRenderer {
    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("EEE dd MMM yyyy, HH:mm", Locale.ENGLISH);
    private static final String DOUBLE = "=".repeat(70);
    private static final String SINGLE = "-".repeat(70);

    private final String currency;

    public TicketRenderer(String currency) {
        this.currency = currency;
    }

    public String text(BookingDetails details) {
        Booking b = details.booking();
        Trip t = details.trip();
        StringBuilder out = new StringBuilder();
        line(out, DOUBLE);
        line(out, "                           BUS E-TICKET");
        line(out, DOUBLE);
        field(out, "Ticket ID", b.ticketId());
        field(out, "Status", b.status().name().replace('_', ' ')
                + (t.status() == ScheduleStatus.CANCELLED ? " (trip cancelled by operator)" : ""));
        field(out, "Booked on", b.bookedAt().format(WHEN));
        line(out, SINGLE);
        field(out, "From", t.source());
        field(out, "To", t.destination());
        field(out, "Departure", t.departureTime().format(WHEN));
        field(out, "Arrival", t.arrivalTime().format(WHEN));
        field(out, "Bus", t.busName() + " [" + t.busType() + "]");
        field(out, "Registration", t.registrationNo());
        line(out, SINGLE);
        line(out, String.format("%-4s %-28s %3s %-6s %-9s %14s",
                "Seat", "Passenger", "Age", "Gender", "Status", "Fare"));
        for (BookedSeat s : b.seats()) {
            String name = s.passengerName().length() > 28 ? s.passengerName().substring(0, 28) : s.passengerName();
            line(out, String.format("%-4d %-28s %3d %-6s %-9s %14s", s.seatNo(), name, s.age(), s.gender(),
                    s.status() == SeatStatus.BOOKED ? "BOOKED" : "CANCELLED", s.total()));
        }
        line(out, SINGLE);
        field(out, "Total paid", currency + " " + b.totalAmount() + " (including tax)");
        if (b.refundAmount().signum() > 0) {
            field(out, "Refunded", currency + " " + b.refundAmount());
        }
        field(out, "Contact", b.contactName() + " | " + b.phone());
        field(out, "Email", b.email());
        line(out, SINGLE);
        line(out, "Please arrive 15 minutes before departure with a photo ID.");
        line(out, DOUBLE);
        return out.toString();
    }

    public byte[] pdf(BookingDetails details) {
        return SimplePdf.fromText(text(details));
    }

    private static void field(StringBuilder out, String label, String value) {
        line(out, String.format("%-13s: %s", label, value));
    }

    private static void line(StringBuilder out, String text) {
        out.append(text).append('\n');
    }
}
