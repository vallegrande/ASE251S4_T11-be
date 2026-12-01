package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.dto.OrderWithDetailsDTO;
import pe.edu.vallegrande.agrimarket.dto.StatusUpdateRequest;
import pe.edu.vallegrande.agrimarket.exception.ResourceNotFoundException;
import pe.edu.vallegrande.agrimarket.model.sql.Order;
import pe.edu.vallegrande.agrimarket.model.sql.OrderStatus;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderDetailRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class OrderLifecycleService {

    private static final String PAYMENT_STATUS_PAID = "PAID";
    private static final String INVALID_CURRENT_STATUS_MESSAGE = "El pedido tiene un estado desconocido";
    private static final String INVALID_TRANSITION_MESSAGE =
            "Transición inválida. El pedido debe estar pagado y avanzar: "
                    + "PAID -> PREPARING -> READY_FOR_PICKUP -> COMPLETED";
    private static final String UNPAID_ORDER_MESSAGE = "No se puede avanzar un pedido sin pago confirmado";
    private static final String INVALID_TARGET_STATUS_MESSAGE =
            "Solo puedes cambiar el pedido a PREPARING, READY_FOR_PICKUP o COMPLETED";
    private static final Set<OrderStatus> ALLOWED_TARGET_STATUSES = Set.of(
            OrderStatus.PREPARING, OrderStatus.READY_FOR_PICKUP, OrderStatus.COMPLETED);

    private final OrderRepository orderRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final PaymentRepository paymentRepository;

    public Mono<OrderWithDetailsDTO> updateStatus(Integer orderId, StatusUpdateRequest request) {
        return parseNextStatus(request.status())
                .flatMap(nextStatus -> findOrder(orderId)
                        .flatMap(order -> transitionStatus(order, nextStatus)));
    }

    private Mono<OrderStatus> parseNextStatus(String status) {
        return Mono.fromCallable(() -> EnumValueParser.parse(
                        status, OrderStatus.class, "status debe ser uno de: " + List.of(OrderStatus.values())))
                .flatMap(nextStatus -> ALLOWED_TARGET_STATUSES.contains(nextStatus)
                        ? Mono.just(nextStatus)
                        : Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_TARGET_STATUS_MESSAGE)));
    }

    private Mono<Order> findOrder(Integer orderId) {
        return orderRepository.findById(orderId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                        "Order no encontrado con id: " + orderId)));
    }

    private Mono<OrderWithDetailsDTO> transitionStatus(Order order, OrderStatus nextStatus) {
        if (nextStatus.name().equals(order.getStatus())) {
            return findOrderWithDetails(order);
        }
        return parseCurrentStatus(order)
                .flatMap(currentStatus -> validateTransition(currentStatus, nextStatus))
                .then(requireConfirmedPayment(order))
                .then(Mono.defer(() -> persistStatus(order, nextStatus)));
    }

    private Mono<OrderStatus> parseCurrentStatus(Order order) {
        return Mono.fromCallable(() -> EnumValueParser.parse(
                order.getStatus(), OrderStatus.class, HttpStatus.CONFLICT, INVALID_CURRENT_STATUS_MESSAGE));
    }

    private Mono<Void> validateTransition(OrderStatus currentStatus, OrderStatus nextStatus) {
        boolean valid = switch (currentStatus) {
            case PAID -> nextStatus == OrderStatus.PREPARING;
            case PREPARING -> nextStatus == OrderStatus.READY_FOR_PICKUP;
            case READY_FOR_PICKUP -> nextStatus == OrderStatus.COMPLETED;
            default -> false;
        };
        if (!valid) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, INVALID_TRANSITION_MESSAGE));
        }
        return Mono.empty();
    }

    private Mono<Void> requireConfirmedPayment(Order order) {
        return paymentRepository.existsByOrderIdAndPaymentStatus(order.getOrderId(), PAYMENT_STATUS_PAID)
                .flatMap(isPaid -> isPaid
                        ? Mono.empty()
                        : Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, UNPAID_ORDER_MESSAGE)));
    }

    private Mono<OrderWithDetailsDTO> persistStatus(Order order, OrderStatus nextStatus) {
        order.setStatus(nextStatus.name());
        order.setUpdatedAt(LocalDateTime.now());
        return orderRepository.save(order).flatMap(this::findOrderWithDetails);
    }

    private Mono<OrderWithDetailsDTO> findOrderWithDetails(Order order) {
        return orderDetailRepository.findByOrderId(order.getOrderId())
                .collectList()
                .map(details -> OrderWithDetailsDTO.from(order, details));
    }
}
