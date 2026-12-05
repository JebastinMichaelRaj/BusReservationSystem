# Sample pages

The PNG files are real screenshots of the running application with the seed data. The same pages in words:

| File | Page | What it shows |
|---|---|---|
| 01-search.png | Book a trip | From / swap / To / Date form, filter by bus type, sort control, one card per departure with times, fare and seats left |
| 02-seat-selection.png | Seat map | Booked seats 1, 2, 7 greyed out, seats 11 and 12 selected, a passenger form per seat, contact form, live total INR 1365.00 |
| 03-confirmation.png | Confirmation | Ticket ID, readable e-ticket, Print / Download PDF / Download text, cancellation checkboxes |
| 04-after-cancel.png | After partial cancellation | Status PARTIALLY CANCELLED, seat 12 cancelled, refund INR 341.25 (50% tier) |
| 05-admin-dashboard.png | Admin dashboard | Revenue, refunds, booking and seat counts, 7-day occupancy by route, recent bookings |
| 06-schedule-conflict.png | Admin schedules | An overlapping departure rejected with the reason |
| 07-manifest.png | Passenger manifest | Seat-by-seat passenger list for one trip |

Text layout of the seat selection page:

```
 BusGo                                   [Book a trip] My bookings  Admin
 From [Bengaluru] <-> To [Chennai]  Date [06-12-2026]  [Search buses]
 ------------------------------------------------------------------------
 Bengaluru -> Chennai | Southern Express | 06 Dec, 06:00
   [XX][XX]   [ 3][ 4]      Passenger in seat 11: name, age, gender
   [ 5][ 6]   [XX][ 8]      Passenger in seat 12: name, age, gender
   [ 9][10]   [**][**]      Contact: name, email, phone
   ...                      2 seat(s): INR 1365.00 incl. 5% tax
   XX booked  ** selected   [Confirm booking]
```

Other files: `ticket-confirmed.txt` and `ticket-confirmed.pdf` (downloaded right after booking),
`ticket-partially-cancelled.txt` (same ticket after cancelling one seat), `api-session.txt`
(requests and responses, including rejected ones).
