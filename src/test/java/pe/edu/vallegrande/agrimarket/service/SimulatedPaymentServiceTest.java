package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.model.sql.Order;
import pe.edu.vallegrande.agrimarket.model.sql.Payment;
import pe.edu.vallegrande.agrimarket.repository.sql.PaymentRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SimulatedPaymentServiceTest {

    private final PaymentRepository paymentRepository = mock(PaymentRepository.class);
    private final SimulatedPaymentService paymentService = new SimulatedPaymentService(paymentRepository);

    @Test
    void createsCashPaymentWithCipAndExpiration() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 11, 21, 12, 0);
        when(paymentRepository.save(any(Payment.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(paymentService.createPendingPayment(order(), "PAGO_EFECTIVO", createdAt))
                .assertNext(payment -> {
                    assertEquals("PAGO_EFECTIVO", payment.getPaymentMethod());
                    assertEquals("PENDING", payment.getPaymentStatus());
                    assertNotNull(payment.getCipCode());
                    assertTrue(payment.getCipCode().matches("\\d{8}"));
                    assertEquals(payment.getCipCode(), payment.getReferenceCode());
                    assertEquals(createdAt.plusHours(24), payment.getExpiresAt());
                    assertEquals(createdAt, payment.getCreatedAt());
                })
                .verifyComplete();
    }

    @Test
    void createsOnlinePaymentWithSimulatedReference() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 11, 21, 12, 0);
        when(paymentRepository.save(any(Payment.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(paymentService.createPendingPayment(order(), "YAPE", createdAt))
                .assertNext(payment -> {
                    assertEquals("YAPE", payment.getPaymentMethod());
                    assertNull(payment.getCipCode());
                    assertTrue(payment.getReferenceCode().startsWith("SIM-"));
                    assertEquals(createdAt.plusMinutes(15), payment.getExpiresAt());
                })
                .verifyComplete();
    }

    private Order order() {
        return Order.builder()
                .orderId(42)
                .totalAmount(new BigDecimal("25.50"))
                .build();
    }
}
