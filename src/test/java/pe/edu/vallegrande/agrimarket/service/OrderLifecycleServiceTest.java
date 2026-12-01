package pe.edu.vallegrande.agrimarket.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.vallegrande.agrimarket.dto.StatusUpdateRequest;
import pe.edu.vallegrande.agrimarket.model.sql.Order;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderDetailRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PaymentRepository;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrderLifecycleServiceTest {

    @Test
    void rejectsTransitionWhenPaymentIsNotConfirmed() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        Order order = Order.builder().orderId(12).status("PAID").build();
        when(orderRepository.findById(12)).thenReturn(Mono.just(order));
        PaymentRepository paymentRepository = mock(PaymentRepository.class);
        when(paymentRepository.existsByOrderIdAndPaymentStatus(12, "PAID")).thenReturn(Mono.just(false));
        OrderLifecycleService service = new OrderLifecycleService(
                orderRepository, mock(OrderDetailRepository.class), paymentRepository);

        StepVerifier.create(service.updateStatus(12, new StatusUpdateRequest("PREPARING")))
                .expectErrorMatches(error -> error instanceof ResponseStatusException exception
                        && exception.getStatusCode() == HttpStatus.CONFLICT
                        && exception.getReason().contains("pago confirmado"))
                .verify();
    }
}
