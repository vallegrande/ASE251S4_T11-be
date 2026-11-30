package pe.edu.vallegrande.agrimarket.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.vallegrande.agrimarket.model.sql.OrderStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EnumValueParserTest {

    @Test
    void parsesTrimmedCaseInsensitiveEnumValues() {
        assertEquals(OrderStatus.READY_FOR_PICKUP,
                EnumValueParser.parse(" ready_for_pickup ", OrderStatus.class, "Invalid status"));
    }

    @Test
    void preservesConfiguredHttpStatusForInvalidValues() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> EnumValueParser.parse(
                        "unknown", OrderStatus.class, HttpStatus.CONFLICT, "Stored status is invalid"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("Stored status is invalid", exception.getReason());
        assertEquals(IllegalArgumentException.class, exception.getCause().getClass());
    }

    @Test
    void rejectsUnknownAndNullValuesAsBadRequests() {
        ResponseStatusException unknownValue = assertThrows(ResponseStatusException.class,
                () -> EnumValueParser.parse("unknown", OrderStatus.class, "Invalid status"));
        ResponseStatusException nullValue = assertThrows(ResponseStatusException.class,
                () -> EnumValueParser.parse(null, OrderStatus.class, "Invalid status"));

        assertEquals(HttpStatus.BAD_REQUEST, unknownValue.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, nullValue.getStatusCode());
    }
}
