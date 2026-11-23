package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.model.mongo.Product;
import pe.edu.vallegrande.agrimarket.repository.mongo.ProductRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.StoreRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderReferenceValidatorTest {

    private final ProductRepository productRepository = mock(ProductRepository.class);
    private final StoreRepository storeRepository = mock(StoreRepository.class);
    private final OrderReferenceValidator validator =
            new OrderReferenceValidator(productRepository, storeRepository);

    @Test
    void rejectsEmptyProductList() {
        StepVerifier.create(validator.validateProductsExist(List.of(), "Debe registrar items"))
                .expectErrorMatches(error -> error instanceof ResponseStatusException exception
                        && exception.getStatusCode() == HttpStatus.BAD_REQUEST
                        && "Debe registrar items".equals(exception.getReason()))
                .verify();
    }

    @Test
    void rejectsNonNumericProductId() {
        StepVerifier.create(validator.validateProductsExist(List.of("invalid"), "Debe registrar items"))
                .expectErrorMatches(error -> error instanceof ResponseStatusException exception
                        && exception.getStatusCode() == HttpStatus.BAD_REQUEST)
                .verify();
    }

    @Test
    void rejectsNullProductIdAsBadRequest() {
        StepVerifier.create(validator.validateProductsExist(java.util.Arrays.asList((String) null),
                        "Debe registrar items"))
                .expectErrorMatches(error -> error instanceof ResponseStatusException exception
                        && exception.getStatusCode() == HttpStatus.BAD_REQUEST)
                .verify();
    }

    @Test
    void acceptsExistingDistinctProductIds() {
        when(productRepository.findAllById(List.of(17L)))
                .thenReturn(Flux.just(Product.builder().id(17L).build()));

        StepVerifier.create(validator.validateProductsExist(List.of("17", "17"), "Debe registrar items"))
                .verifyComplete();
    }
}
