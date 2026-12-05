-- Bus Reservation System schema (MySQL 8.0.16+ is required for CHECK constraints)
-- WARNING: re-running this script drops and recreates all tables.
CREATE DATABASE IF NOT EXISTS bus_reservation CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE bus_reservation;

DROP TABLE IF EXISTS booking_seats;
DROP TABLE IF EXISTS bookings;
DROP TABLE IF EXISTS schedules;
DROP TABLE IF EXISTS routes;
DROP TABLE IF EXISTS buses;

CREATE TABLE buses (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    registration_no VARCHAR(20)  NOT NULL UNIQUE,
    name            VARCHAR(80)  NOT NULL,
    bus_type        ENUM('SEATER','AC_SEATER','SLEEPER','AC_SLEEPER') NOT NULL,
    total_seats     INT          NOT NULL,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_bus_seats CHECK (total_seats BETWEEN 10 AND 60)
) ENGINE=InnoDB;

CREATE TABLE routes (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    source           VARCHAR(60) NOT NULL,
    destination      VARCHAR(60) NOT NULL,
    distance_km      INT         NOT NULL,
    duration_minutes INT         NOT NULL,
    CONSTRAINT uq_route UNIQUE (source, destination),
    CONSTRAINT chk_route_cities   CHECK (source <> destination),
    CONSTRAINT chk_route_distance CHECK (distance_km > 0),
    CONSTRAINT chk_route_duration CHECK (duration_minutes > 0)
) ENGINE=InnoDB;

CREATE TABLE schedules (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    bus_id         BIGINT        NOT NULL,
    route_id       BIGINT        NOT NULL,
    departure_time DATETIME      NOT NULL,
    arrival_time   DATETIME      NOT NULL,
    fare           DECIMAL(10,2) NOT NULL,
    status         ENUM('SCHEDULED','CANCELLED') NOT NULL DEFAULT 'SCHEDULED',
    CONSTRAINT fk_schedule_bus   FOREIGN KEY (bus_id)   REFERENCES buses(id),
    CONSTRAINT fk_schedule_route FOREIGN KEY (route_id) REFERENCES routes(id),
    CONSTRAINT chk_schedule_times CHECK (arrival_time > departure_time),
    CONSTRAINT chk_schedule_fare  CHECK (fare > 0),
    INDEX idx_schedule_bus_time (bus_id, departure_time),
    INDEX idx_schedule_route_time (route_id, departure_time)
) ENGINE=InnoDB;

CREATE TABLE bookings (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    ticket_id     VARCHAR(24)   NOT NULL UNIQUE,
    schedule_id   BIGINT        NOT NULL,
    contact_name  VARCHAR(60)   NOT NULL,
    email         VARCHAR(120)  NOT NULL,
    phone         VARCHAR(16)   NOT NULL,
    total_amount  DECIMAL(10,2) NOT NULL,
    refund_amount DECIMAL(10,2) NOT NULL DEFAULT 0,
    status        ENUM('CONFIRMED','PARTIALLY_CANCELLED','CANCELLED') NOT NULL DEFAULT 'CONFIRMED',
    booked_at     DATETIME      NOT NULL,
    CONSTRAINT fk_booking_schedule FOREIGN KEY (schedule_id) REFERENCES schedules(id),
    CONSTRAINT uq_booking_schedule UNIQUE (id, schedule_id),
    INDEX idx_booking_contact (email, phone)
) ENGINE=InnoDB;

CREATE TABLE booking_seats (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    booking_id     BIGINT        NOT NULL,
    schedule_id    BIGINT        NOT NULL,
    seat_no        INT           NOT NULL,
    passenger_name VARCHAR(60)   NOT NULL,
    age            INT           NOT NULL,
    gender         ENUM('MALE','FEMALE','OTHER') NOT NULL,
    base_fare      DECIMAL(10,2) NOT NULL,
    tax            DECIMAL(10,2) NOT NULL,
    refund_amount  DECIMAL(10,2) NOT NULL DEFAULT 0,
    status         ENUM('BOOKED','CANCELLED') NOT NULL DEFAULT 'BOOKED',
    cancelled_at   DATETIME      NULL,
    -- 1 while the seat is held, NULL once cancelled. A UNIQUE index ignores NULLs, so the
    -- database itself guarantees at most one live booking per (trip, seat).
    active_flag    TINYINT GENERATED ALWAYS AS (IF(status = 'BOOKED', 1, NULL)) STORED,
    CONSTRAINT fk_seat_booking FOREIGN KEY (booking_id, schedule_id) REFERENCES bookings(id, schedule_id),
    CONSTRAINT uq_live_seat UNIQUE (schedule_id, seat_no, active_flag),
    CONSTRAINT chk_seat_no  CHECK (seat_no > 0),
    CONSTRAINT chk_seat_age CHECK (age BETWEEN 1 AND 120)
) ENGINE=InnoDB;
