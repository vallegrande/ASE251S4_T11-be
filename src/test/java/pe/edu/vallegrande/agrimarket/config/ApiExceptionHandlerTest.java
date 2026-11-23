package pe.edu.vallegrande.agrimarket.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void returnsUsefulClientMessageForInvalidArguments() {
        StepVerifier.create(handler.handleIllegalArgumentException(
                        new IllegalArgumentException("Fecha invalida")))
                .assertNext(response -> {
                    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
                    assertEquals("Fecha invalida", response.getBody().get("message"));
                })
                .verifyComplete();
    }
}
