package com.busres.service;

import com.busres.exception.ApiException;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Pattern;

/** Input checks shared by all services. Each method returns the normalised value. */
public final class Validator {
    private static final Pattern PERSON = Pattern.compile("[\\p{L}\\p{M}][\\p{L}\\p{M} .'-]{1,59}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+");
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9]{10,15}");
    private static final Pattern REGISTRATION = Pattern.compile("[A-Z0-9-]{4,20}");

    private Validator() {
    }

    public static <T> T required(T value, String field) {
        if (value == null) {
            throw ApiException.badRequest(field + " is required");
        }
        return value;
    }

    public static String text(String value, String field, int max) {
        String trimmed = required(value, field).trim();
        if (trimmed.isEmpty() || trimmed.length() > max || trimmed.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.badRequest(field + " must be 1 to " + max + " printable characters");
        }
        return trimmed;
    }

    public static String personName(String value, String field) {
        String trimmed = required(value, field).trim();
        if (!PERSON.matcher(trimmed).matches()) {
            throw ApiException.badRequest(field + " must be 2 to 60 letters (spaces . ' - allowed)");
        }
        return trimmed;
    }

    public static String email(String value) {
        String normalised = required(value, "email").trim().toLowerCase(Locale.ROOT);
        if (normalised.length() > 120 || !EMAIL.matcher(normalised).matches()) {
            throw ApiException.badRequest("Enter a valid email address");
        }
        return normalised;
    }

    public static String phone(String value) {
        String normalised = required(value, "phone").replaceAll("[\\s()-]", "");
        if (!PHONE.matcher(normalised).matches()) {
            throw ApiException.badRequest("Phone must be 10 to 15 digits, optionally starting with +");
        }
        return normalised;
    }

    public static String registrationNo(String value) {
        String normalised = required(value, "registrationNo").replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        if (!REGISTRATION.matcher(normalised).matches()) {
            throw ApiException.badRequest("Registration number must be 4 to 20 letters, digits or hyphens");
        }
        return normalised;
    }

    public static int range(Integer value, String field, int min, int max) {
        int number = required(value, field);
        if (number < min || number > max) {
            throw ApiException.badRequest(field + " must be between " + min + " and " + max);
        }
        return number;
    }

    public static BigDecimal fare(BigDecimal value) {
        BigDecimal fare = required(value, "fare");
        if (fare.signum() <= 0 || fare.compareTo(new BigDecimal("100000")) > 0
                || fare.stripTrailingZeros().scale() > 2) {
            throw ApiException.badRequest("fare must be above 0, at most 100000, with up to 2 decimals");
        }
        return fare.setScale(2);
    }
}
