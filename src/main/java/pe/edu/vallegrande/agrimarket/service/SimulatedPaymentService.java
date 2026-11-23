package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.model.sql.Order;
import pe.edu.vallegrande.agrimarket.model.sql.Payment;
import pe.edu.vallegrande.agrimarket.repository.sql.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.security.SecureRandom;

@Service
@RequiredArgsConstructor
public class SimulatedPaymentService {

    private static final int CASH_PAYMENT_EXPIRATION_HOURS = 24;
    private static final int ONLINE_PAYMENT_EXPIRATION_MINUTES = 15;
    private static final int CIP_CODE_DIGITS = 8;
    private static final int CIP_CODE_BOUND = 100_000_000;
    private static final String CASH_PAYMENT_METHOD = "PAGO_EFECTIVO";
    private static final String PENDING_PAYMENT_STATUS = "PENDING";
    private static final String SIMULATED_REFERENCE_PREFIX = "SIM-";
    private static final Set<String> SUPPORTED_PAYMENT_METHODS = Set.of(
            "YAPE", "TARJETA_CREDITO", CASH_PAYMENT_METHOD);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final PaymentRepository paymentRepository;

    public boolean supports(String paymentMethod) {
        return SUPPORTED_PAYMENT_METHODS.contains(paymentMethod);
    }

    public Mono<Payment> createPendingPayment(Order order, String paymentMethod, LocalDateTime now) {
        PaymentData paymentData = generatePaymentData(paymentMethod, now);
        Payment payment = buildPendingPayment(order, paymentMethod, now, paymentData);
        return persist(payment);
    }

    private PaymentData generatePaymentData(String paymentMethod, LocalDateTime now) {
        boolean cashPayment = CASH_PAYMENT_METHOD.equals(paymentMethod);
        LocalDateTime expiresAt = now.plus(cashPayment
                ? Duration.ofHours(CASH_PAYMENT_EXPIRATION_HOURS)
                : Duration.ofMinutes(ONLINE_PAYMENT_EXPIRATION_MINUTES));
        String cipCode = cashPayment ? generateCipCode() : null;
        String referenceCode = cashPayment ? cipCode : generateReferenceCode();
        return new PaymentData(referenceCode, cipCode, expiresAt);
    }

    private String generateCipCode() {
        return String.format(Locale.ROOT, "%0" + CIP_CODE_DIGITS + "d",
                SECURE_RANDOM.nextInt(CIP_CODE_BOUND));
    }

    private String generateReferenceCode() {
        return SIMULATED_REFERENCE_PREFIX
                + UUID.randomUUID().toString().substring(0, CIP_CODE_DIGITS);
    }

    private Payment buildPendingPayment(
            Order order, String paymentMethod, LocalDateTime now, PaymentData paymentData) {
        return Payment.builder()
                .orderId(order.getOrderId())
                .paymentMethod(paymentMethod)
                .paymentStatus(PENDING_PAYMENT_STATUS)
                .amount(order.getTotalAmount())
                .referenceCode(paymentData.referenceCode())
                .cipCode(paymentData.cipCode())
                .expiresAt(paymentData.expiresAt())
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private Mono<Payment> persist(Payment payment) {
        return paymentRepository.save(payment);
    }

    private record PaymentData(String referenceCode, String cipCode, LocalDateTime expiresAt) {
    }
}
