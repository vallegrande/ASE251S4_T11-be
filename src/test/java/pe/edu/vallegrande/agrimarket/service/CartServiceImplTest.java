package pe.edu.vallegrande.agrimarket.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.vallegrande.agrimarket.repository.mongo.CartRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.CustomerRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.ProductRepository;
import pe.edu.vallegrande.agrimarket.service.impl.CartServiceImpl;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.mock;

class CartServiceImplTest {

    private final CartServiceImpl cartService = new CartServiceImpl(
            mock(CartRepository.class),
            mock(CustomerRepository.class),
            mock(ProductRepository.class),
            mock(CheckoutService.class));

    @Test
    void rejectsQuantityBelowTheNamedMinimum() {
        StepVerifier.create(cartService.addItem(null, "valid-session-token", "1", 0))
                .expectErrorMatches(error -> error instanceof ResponseStatusException exception
                        && exception.getStatusCode() == HttpStatus.BAD_REQUEST
                        && exception.getReason().contains("entre 1 y 10000"))
                .verify();
    }
}
