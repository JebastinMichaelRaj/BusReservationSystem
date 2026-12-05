package com.busres.service;

import com.busres.exception.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValidatorAndTicketTest {

    @Test
    void normalisesValidInput() {
        assertEquals("a.b@example.com", Validator.email("  A.B@Example.com "));
        assertEquals("+919876543210", Validator.phone("+91 98765-43210"));
        assertEquals("Mary O'Neil", Validator.personName(" Mary O'Neil ", "name"));
    }

    @Test
    void rejectsInvalidInput() {
        assertThrows(ApiException.class, () -> Validator.email("no-at-sign"));
        assertThrows(ApiException.class, () -> Validator.phone("12345"));
        assertThrows(ApiException.class, () -> Validator.personName("<script>", "name"));
        assertThrows(ApiException.class, () -> Validator.range(0, "age", 1, 120));
        assertThrows(ApiException.class, () -> Validator.fare(new BigDecimal("10.005")));
        assertThrows(ApiException.class, () -> Validator.fare(BigDecimal.ZERO));
        assertThrows(ApiException.class, () -> Validator.text("a\nb", "name", 10));
    }

    @Test
    void ticketIdsHaveTheExpectedShapeAndDiffer() {
        TicketIdGenerator generator = new TicketIdGenerator();
        String first = generator.next(LocalDate.of(2030, 1, 5));
        assertTrue(first.matches("BRS-20300105-[2-9A-HJ-NP-Z]{10}"), first);
        assertNotEquals(first, generator.next(LocalDate.of(2030, 1, 5)));
    }

    @Test
    void pdfHasHeaderTrailerAndEscapedText() {
        String pdf = new String(SimplePdf.fromText("Hello (world) \\ test"), StandardCharsets.ISO_8859_1);
        assertTrue(pdf.startsWith("%PDF-1.4"));
        assertTrue(pdf.endsWith("%%EOF\n"));
        assertTrue(pdf.contains("(Hello \\(world\\) \\\\ test) Tj"));
    }
}
