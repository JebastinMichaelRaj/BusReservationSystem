-- Demo data. Run once, right after schema.sql. Trip dates are relative to today.
USE bus_reservation;

INSERT INTO buses (id, registration_no, name, bus_type, total_seats) VALUES
 (1, 'KA01AB1234', 'Southern Express',  'AC_SEATER',  40),
 (2, 'TN09CD5678', 'Coromandel Rider',  'SEATER',     44),
 (3, 'KA05EF9012', 'Night Voyager',     'AC_SLEEPER', 30),
 (4, 'MH12GH3456', 'Sahyadri Cruiser',  'AC_SEATER',  36);

INSERT INTO routes (id, source, destination, distance_km, duration_minutes) VALUES
 (1, 'Bengaluru', 'Chennai',   350, 360),
 (2, 'Chennai',   'Bengaluru', 350, 360),
 (3, 'Bengaluru', 'Hyderabad', 570, 540),
 (4, 'Hyderabad', 'Bengaluru', 570, 540),
 (5, 'Mumbai',    'Pune',      150, 210),
 (6, 'Pune',      'Mumbai',    150, 210);

-- 30 days of departures, starting tomorrow. Each bus shuttles out and back with no overlaps.
INSERT INTO schedules (bus_id, route_id, departure_time, arrival_time, fare)
WITH RECURSIVE days(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM days WHERE n < 30),
trips(bus_id, route_id, dep, mins, fare) AS (
    SELECT 1, 1, '06:00:00', 360, 650.00  UNION ALL
    SELECT 1, 2, '15:00:00', 360, 650.00  UNION ALL
    SELECT 2, 2, '07:30:00', 360, 480.00  UNION ALL
    SELECT 2, 1, '16:30:00', 360, 480.00  UNION ALL
    SELECT 4, 5, '08:00:00', 210, 420.00  UNION ALL
    SELECT 4, 6, '14:00:00', 210, 420.00
)
SELECT t.bus_id, t.route_id,
       TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL d.n DAY), t.dep),
       DATE_ADD(TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL d.n DAY), t.dep), INTERVAL t.mins MINUTE),
       t.fare
FROM days d CROSS JOIN trips t
ORDER BY d.n, t.bus_id, t.dep;

-- Overnight sleeper: Hyderabad on odd days, back to Bengaluru on even days.
INSERT INTO schedules (bus_id, route_id, departure_time, arrival_time, fare)
WITH RECURSIVE days(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM days WHERE n < 30)
SELECT 3, IF(n % 2 = 1, 3, 4),
       TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL n DAY), '21:00:00'),
       TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL n + 1 DAY), '06:00:00'),
       1200.00
FROM days ORDER BY n;

-- Two sample bookings on tomorrow's first Bengaluru -> Chennai trip.
SET @trip = (SELECT id FROM schedules WHERE bus_id = 1 AND route_id = 1 ORDER BY departure_time LIMIT 1);

INSERT INTO bookings (id, ticket_id, schedule_id, contact_name, email, phone, total_amount, booked_at) VALUES
 (1, 'BRS-DEMO-AAAA2222', @trip, 'Asha Rao',   'asha@example.com',  '9876500001', 1365.00, NOW()),
 (2, 'BRS-DEMO-BBBB3333', @trip, 'Vikram Das', 'vikram@example.com','9876500002',  682.50, NOW());

INSERT INTO booking_seats (booking_id, schedule_id, seat_no, passenger_name, age, gender, base_fare, tax) VALUES
 (1, @trip, 1, 'Asha Rao',   31, 'FEMALE', 650.00, 32.50),
 (1, @trip, 2, 'Nikhil Rao', 34, 'MALE',   650.00, 32.50),
 (2, @trip, 7, 'Vikram Das', 45, 'MALE',   650.00, 32.50);
