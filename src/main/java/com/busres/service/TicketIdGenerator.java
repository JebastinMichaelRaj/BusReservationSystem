package com.busres.service;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/** Ids like BRS-20261204-7KQ3XM9D4P. Random, so they cannot be guessed from one another. */
public final class TicketIdGenerator {
    // No 0/O or 1/I, to avoid transcription mistakes.
    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int RANDOM_LENGTH = 10;

    private final SecureRandom random = new SecureRandom();

    public String next(LocalDate date) {
        StringBuilder id = new StringBuilder("BRS-")
                .append(date.format(DateTimeFormatter.BASIC_ISO_DATE)).append('-');
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            id.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return id.toString();
    }
}
