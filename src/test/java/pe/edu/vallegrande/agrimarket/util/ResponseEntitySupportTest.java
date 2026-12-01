package pe.edu.vallegrande.agrimarket.util;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResponseEntitySupportTest {

    @Test
    void buildsNotFoundResponseForEmptyControllerResults() {
        assertEquals(HttpStatus.NOT_FOUND, ResponseEntitySupport.<String>notFound().block().getStatusCode());
    }
}
