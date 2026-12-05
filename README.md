# Bus Reservation System ("BusGo")

A browser-based bus booking application in Java with a MySQL database: passengers search, pick seats,
book, print tickets and cancel; operators manage buses, routes and departures from an admin dashboard.

## Features

**Passengers**
- Search by origin, destination and date; filter by bus type; sort by time, fare or free seats
- Seat map (2+2 seater, 2+1 sleeper) that refreshes every 4 seconds and drops a selected seat if someone else books it
- Up to 6 seats per booking, with name, age and gender per passenger
- Instant confirmation with a random, unique ticket ID
- Ticket view, browser printing, PDF and text download
- Find one ticket (ticket ID + email) or all bookings (email + phone)
- Full or partial (per seat) cancellation, with the refund shown before you confirm

**Operators**
- Dashboard: net revenue, sales, refunds, seats held, 7-day occupancy, recent bookings
- Add buses, activate or deactivate them; add or delete routes
- Create departures; edit fare (and time, while unbooked); cancel a trip with automatic 100% refunds
- Passenger manifest per trip
- Rejection of overlapping, unrealistic, past or duplicate entries

## Architecture

```
 Browser (index.html, app.js, admin.js)
        |  HTTP + JSON
 +------v------------------------------------------------------+
 | web      WebServer -> Router -> PublicApi / AdminApi        |  auth, parsing, error mapping
 +------+------------------------------------------------------+
 | service  BookingService  ScheduleService  ReportService     |  rules, validation, transactions
 |          RefundPolicy  ScheduleRules  Validator  Ticket*    |
 +------+------------------------------------------------------+
 | dao      BusDao  RouteDao  ScheduleDao  BookingDao  Report  |  SQL (prepared statements only)
 +------+------------------------------------------------------+
 | db       Database (HikariCP pool, commit/rollback/retry)    |
 +------+------------------------------------------------------+
        |  JDBC
     MySQL 8: buses, routes, schedules, bookings, booking_seats
```

### How double booking is prevented
1. A booking runs in one transaction that first locks the trip row (`SELECT ... FOR UPDATE`), so
   requests for the same trip are processed one at a time. All seats are saved, or none.
2. As a second guard, `booking_seats` has a unique index on `(schedule_id, seat_no, active_flag)`.
   `active_flag` is a generated column: 1 while booked, NULL when cancelled. The database therefore
   refuses a second live booking of a seat, while cancelled seats can be sold again.

Cancellation and trip cancellation take the same trip lock, so a seat cannot be refunded twice.
Schedule creation locks the bus row, so two admins cannot create clashing trips at the same moment.
Transactions use READ COMMITTED; deadlocks and lock timeouts are retried up to 3 times.

## Technology stack

| Layer | Choice |
|---|---|
| Language | Java 17+ |
| Web | JDK built-in `com.sun.net.httpserver` (no framework) |
| Data access | Plain JDBC with a DAO layer, HikariCP |
| Database | MySQL 8.0.16+ |
| JSON | Jackson |
| PDF | Small built-in writer (`SimplePdf`) |
| UI | HTML, CSS, vanilla JavaScript |
| Build / test | Maven, JUnit 5 |

Plain JDBC was chosen over Spring Boot so that every query, lock and transaction boundary is visible.

## Database setup

You need JDK 17+, Maven 3.8+ and MySQL 8. From the project folder:

```bash
mysql -u root -p < database/schema.sql    # creates database bus_reservation (DROPS existing tables)
mysql -u root -p < database/seed.sql      # demo data; run once after schema.sql
```
On Windows run these in `cmd`, not PowerShell (PowerShell does not support `<`).

Create an application user (pick your own password):
```sql
CREATE USER 'busapp'@'localhost' IDENTIFIED BY 'choose-a-password';
GRANT SELECT, INSERT, UPDATE, DELETE ON bus_reservation.* TO 'busapp'@'localhost';
```

## Build and run

1. Edit `config/application.properties`: set `db.username`, `db.password` and `admin.password`
   (at least 8 characters; the admin area stays disabled until you change it).
2. Build and start from the project folder:
   ```bash
   mvn clean package
   java -jar target/bus-reservation.jar
   ```
3. Open http://127.0.0.1:8080/

A different config file can be passed as the first argument. Any setting can be overridden by an
environment variable, for example `BRS_DB_PASSWORD` or `BRS_ADMIN_PASSWORD`.

### Tests
Unit tests need nothing. Integration tests need a **separate, disposable** database whose name ends
in `_test`; every table in it is dropped before each test.
```bash
mysql -u root -p -e "CREATE DATABASE bus_reservation_test;
  CREATE USER 'bustest'@'localhost' IDENTIFIED BY 'choose-a-password';
  GRANT ALL ON bus_reservation_test.* TO 'bustest'@'localhost';"
export BRS_TEST_DB_URL=jdbc:mysql://localhost:3306/bus_reservation_test
export BRS_TEST_DB_USER=bustest
export BRS_TEST_DB_PASSWORD=choose-a-password
mvn test
```
Without `BRS_TEST_DB_URL` the integration tests are reported as **skipped**; check the skip count.

### Verification status of this release
- Compiled with JDK 21 targeting Java 17; all 28 tests passed against MySQL 8.0.46 with none skipped.
- The browser flows were exercised with an automated Chromium session.
- The build environment could not reach Maven Central. Verification therefore used `javac` with
  Ubuntu's library packages (MariaDB JDBC driver 2.7.6, HikariCP 2.7.9, Jackson 2.14, SLF4J 1.7).
  **`mvn clean package` and the MySQL Connector/J driver named in `pom.xml` have not been run.**

## How to use each feature

| Task | Steps |
|---|---|
| Search | *Book a trip*: choose From, To, Date, press **Search buses**. Use the filter and sort controls. |
| Book | **Select seats**, click free seats, fill in each passenger and the contact details, **Confirm booking**. |
| Ticket | Shown after booking. Use **Print**, **Download PDF** or **Download text**. |
| Find a booking | *My bookings*: ticket ID + email, or email + phone to list all. |
| Cancel | Open the ticket, tick the seats, **Cancel and see refund**, confirm. |
| Admin sign-in | *Admin*: username and password from the config file. |
| Add bus / route | *Buses* or *Routes* tab, fill the form, **Save**. |
| Add departure | *Schedules* tab: bus, route, departure, optional arrival, fare, **Save**. |
| Edit / cancel trip | **Edit** or **Cancel** on the trip row. Use "Show 7 days from" to move through dates. |
| Manifest | **Manifest** on the trip row. |

Demo ticket from the seed data: `BRS-DEMO-AAAA2222`, email `asha@example.com`.

### API summary
| Method and path | Purpose |
|---|---|
| GET `/api/config`, `/api/cities` | UI settings, city list |
| GET `/api/trips?from=&to=&date=` | Search |
| GET `/api/trips/{id}` | Trip and booked seats |
| POST `/api/bookings` | Book |
| POST `/api/my-bookings` | List by email and phone |
| GET `/api/bookings/{ticket}?email=` (also `/ticket.txt`, `/ticket.pdf`, `/refund-quote`) | View, download, quote |
| POST `/api/bookings/{ticket}/cancel` | Cancel all or listed seats |
| `/api/admin/...` (HTTP Basic) | dashboard, buses, routes, schedules, cancel, manifest |

## Project structure

```
BusReservationSystem/
  pom.xml  README.md  .gitignore
  config/application.properties      database, server, admin and business settings
  database/schema.sql, seed.sql
  src/main/java/com/busres/
    App.java        entry point
    config/         settings loader
    db/             connection pool and transactions
    model/          records and enums
    dao/            SQL
    service/        business rules and tickets
    exception/      API and data errors
    web/            HTTP server, routing, endpoints
  src/main/resources/web/            browser UI
  src/test/java/com/busres/          service/ unit tests, integration/ MySQL tests
  sample-output/                     screenshots, tickets, API transcript
```

## Assumptions

- **Money:** INR; fare is per seat per trip, the same for every seat; 5% tax added per seat.
- **Payment** is assumed to succeed immediately. No gateway; refunds are recorded, not transferred.
- **Refunds** (by time before departure, applied to fare + tax):

  | Notice | Refund |
  |---|---|
  | 48 h or more | 90% |
  | 24 h to under 48 h | 75% |
  | 6 h to under 24 h | 50% |
  | 2 h to under 6 h | 25% |
  | under 2 h | cancellation not allowed |
  | operator cancels the trip | 100% |

- **Booking** closes 15 minutes before departure; 1 to 6 seats per booking.
- **Time:** one operator time zone (`app.timezone`, default `Asia/Kolkata`); all times are local to it.
- **Scheduling:** 30 minutes minimum turnaround; 360 minutes if the bus must move empty to another
  city; departures up to 180 days ahead; journey time 75% to 200% of the route's standard duration.
- **Buses** have 10 to 60 seats numbered from 1. Routes are one-way, point to point.
- **Accounts:** passengers have none; there is a single admin login.
- **Seed data:** 30 days of trips starting the day after you run it, based on the database server's date.
  Reload schema and seed when they run out.

## Known limitations

- No HTTPS. The server listens on localhost by default; put a TLS reverse proxy in front before
  exposing it, because admin credentials and personal data travel in clear text otherwise.
- No rate limiting or login lockout. "All my bookings" relies only on knowing the email and phone,
  and ticket links carry the email in the URL. A real deployment should use OTP or user accounts.
- The JDK HTTP server is suited to modest load and has little protection against slow clients.
- No temporary seat hold: a selected seat can be taken before you confirm (you are told, and nothing is double-booked).
- No idempotency key: if a confirmation is lost, resubmitting reports the seats as taken (check "My bookings").
- Seat availability is polled, not pushed.
- No email or SMS delivery, intermediate stops, boarding points, promo codes or multi-currency.
- Buses and routes cannot be edited after creation (deactivate or delete and recreate).
- PDF tickets are one page and support Latin characters only; other characters print as `?`.
- Schema changes are not versioned (no migration tool).
- "My bookings" returns at most 50 records.
