package pe.edu.vallegrande.agrimarket.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

public final class EnumValueParser {

    private EnumValueParser() {
    }

    public static <E extends Enum<E>> E parse(
            String value, Class<E> enumType, String errorMessage) {
        return parse(value, enumType, HttpStatus.BAD_REQUEST, errorMessage);
    }

    public static <E extends Enum<E>> E parse(
            String value, Class<E> enumType, HttpStatus errorStatus, String errorMessage) {
        try {
            return Enum.valueOf(enumType, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new ResponseStatusException(errorStatus, errorMessage, exception);
        }
    }
}
