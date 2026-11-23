package pe.edu.vallegrande.agrimarket.util;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

public final class ValueParser {

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("d.M.yyyy"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd"));

    private ValueParser() {
    }

    public static String value(Map<String, String> row, String... keys) {
        for (String key : keys) {
            String value = row.get(key);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    public static String required(Map<String, String> row, String field, String... keys) {
        String value = value(row, keys);
        if (value == null) {
            throw new IllegalArgumentException("Falta el campo obligatorio: " + field);
        }
        return value;
    }

    public static Boolean parseBoolean(String value, Boolean defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toLowerCase();
        return switch (normalized) {
            case "true", "1", "si", "sí", "yes", "y", "activo", "activa" -> Boolean.TRUE;
            case "false", "0", "no", "n", "inactivo", "inactiva" -> Boolean.FALSE;
            default -> throw new IllegalArgumentException("Valor booleano invalido: " + value);
        };
    }

    public static Integer parseInteger(String value, Integer defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Numero entero invalido: " + value);
        }
    }

    public static BigDecimal parseBigDecimal(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim().replace(",", "."));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Numero decimal invalido: " + value);
        }
    }

    public static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        DateTimeParseException lastParseException = null;
        // Imports accept several common date formats; reject the value only after all have failed.
        for (DateTimeFormatter format : DATE_FORMATS) {
            try {
                return LocalDate.parse(trimmed, format);
            } catch (DateTimeParseException exception) {
                lastParseException = exception;
            }
        }
        throw new IllegalArgumentException(
                "Fecha invalida; formatos aceptados: yyyy-MM-dd, d/M/yyyy, d-M-yyyy, d.M.yyyy, yyyy/MM/dd: "
                        + value,
                lastParseException);
    }
}
