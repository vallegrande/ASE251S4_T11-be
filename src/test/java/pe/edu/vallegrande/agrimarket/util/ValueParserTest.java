package pe.edu.vallegrande.agrimarket.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValueParserTest {

    @Test
    void parsesSupportedImportDateFormats() {
        assertEquals(LocalDate.of(2026, 11, 23), ValueParser.parseDate("2026-11-23"));
        assertEquals(LocalDate.of(2026, 11, 23), ValueParser.parseDate("23/11/2026"));
        assertEquals(LocalDate.of(2026, 11, 23), ValueParser.parseDate("2026/11/23"));
    }

    @Test
    void reportsAcceptedFormatsAndRetainsLastParseFailure() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> ValueParser.parseDate("not-a-date"));

        assertTrue(exception.getMessage().contains("yyyy-MM-dd"));
        assertTrue(exception.getMessage().contains("yyyy/MM/dd"));
        assertTrue(exception.getCause() instanceof DateTimeParseException);
    }
}
