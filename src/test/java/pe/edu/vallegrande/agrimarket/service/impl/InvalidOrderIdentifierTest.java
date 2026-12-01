package pe.edu.vallegrande.agrimarket.service.impl;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.vallegrande.agrimarket.dto.CreateOrderRequest;
import pe.edu.vallegrande.agrimarket.dto.CreatePurchaseOrderRequest;
import pe.edu.vallegrande.agrimarket.dto.OrderItemDTO;
import pe.edu.vallegrande.agrimarket.dto.PurchaseOrderItemDTO;
import pe.edu.vallegrande.agrimarket.model.mongo.Product;
import pe.edu.vallegrande.agrimarket.model.sql.OrderStatus;
import pe.edu.vallegrande.agrimarket.repository.mongo.CustomerRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.ProductRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.SupplierRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderDetailRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PurchaseOrderDetailRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PurchaseOrderRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.StoreRepository;
import pe.edu.vallegrande.agrimarket.service.InventoryService;
import pe.edu.vallegrande.agrimarket.service.OrderLifecycleService;
import pe.edu.vallegrande.agrimarket.service.OrderReferenceValidator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import org.springframework.transaction.reactive.TransactionalOperator;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InvalidOrderIdentifierTest {

    @Test
    void rejectsMalformedCustomerIdAsBadRequest() {
        OrderReferenceValidator referenceValidator = referenceValidatorWithExistingProduct();
        OrderServiceImpl service = new OrderServiceImpl(
                mock(OrderRepository.class),
                mock(OrderDetailRepository.class),
                mock(CustomerRepository.class),
                referenceValidator,
                mock(OrderLifecycleService.class),
                passthroughTransactionalOperator());
        CreateOrderRequest request = CreateOrderRequest.builder()
                .orderDate(LocalDateTime.now())
                .status(OrderStatus.PENDING.name())
                .deliveryType("recogida")
                .customerId("not-a-number")
                .items(List.of(OrderItemDTO.builder()
                        .quantity(1)
                        .unitPrice(BigDecimal.ONE)
                        .productId("1")
                        .build()))
                .build();

        StepVerifier.create(service.create(request))
                .expectErrorMatches(error -> error instanceof ResponseStatusException exception
                        && exception.getStatusCode() == HttpStatus.BAD_REQUEST)
                .verify();
    }

    @Test
    void rejectsMalformedSupplierIdAsBadRequest() {
        OrderReferenceValidator referenceValidator = referenceValidatorWithExistingProduct();
        PurchaseOrderServiceImpl service = new PurchaseOrderServiceImpl(
                mock(PurchaseOrderRepository.class),
                mock(PurchaseOrderDetailRepository.class),
                mock(SupplierRepository.class),
                referenceValidator,
                mock(InventoryService.class),
                passthroughTransactionalOperator());
        CreatePurchaseOrderRequest request = new CreatePurchaseOrderRequest();
        request.setPurchaseOrderDate(LocalDateTime.now());
        request.setStatus("PENDING");
        request.setSupplierId("not-a-number");
        request.setItems(List.of(new PurchaseOrderItemDTO(1, BigDecimal.ONE, "1")));

        StepVerifier.create(service.create(request))
                .expectErrorMatches(error -> error instanceof ResponseStatusException exception
                        && exception.getStatusCode() == HttpStatus.BAD_REQUEST)
                .verify();
    }

    private OrderReferenceValidator referenceValidatorWithExistingProduct() {
        ProductRepository productRepository = mock(ProductRepository.class);
        when(productRepository.findAllById(List.of(1L)))
                .thenReturn(reactor.core.publisher.Flux.just(Product.builder().id(1L).build()));
        return new OrderReferenceValidator(productRepository, mock(StoreRepository.class));
    }

    private TransactionalOperator passthroughTransactionalOperator() {
        TransactionalOperator operator = mock(TransactionalOperator.class);
        when(operator.transactional(org.mockito.ArgumentMatchers.<Mono<Object>>any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        return operator;
    }
}
