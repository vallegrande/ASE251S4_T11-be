package pe.edu.vallegrande.agrimarket.service.impl;

import pe.edu.vallegrande.agrimarket.service.*;
import pe.edu.vallegrande.agrimarket.dto.CreateOrderRequest;
import pe.edu.vallegrande.agrimarket.dto.OrderItemDTO;
import pe.edu.vallegrande.agrimarket.dto.OrderWithDetailsDTO;
import pe.edu.vallegrande.agrimarket.dto.StatusUpdateRequest;
import pe.edu.vallegrande.agrimarket.dto.UpdateOrderRequest;
import pe.edu.vallegrande.agrimarket.exception.ResourceNotFoundException;
import pe.edu.vallegrande.agrimarket.model.sql.Order;
import pe.edu.vallegrande.agrimarket.model.sql.OrderDeliveryType;
import pe.edu.vallegrande.agrimarket.model.sql.OrderDetail;
import pe.edu.vallegrande.agrimarket.model.sql.OrderStatus;
import pe.edu.vallegrande.agrimarket.repository.mongo.CustomerRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderDetailRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final String PAYMENT_STATUS_PAID = "PAID";
    private static final String INVALID_ORDER_STATUS_MESSAGE = "status no es válido para una orden";
    private static final String INVALID_CURRENT_ORDER_STATUS_MESSAGE = "El pedido tiene un estado desconocido";
    private static final String INVALID_ORDER_TRANSITION_MESSAGE =
            "Transición inválida. El pedido debe estar pagado y avanzar: "
                    + "PAID -> PREPARING -> READY_FOR_PICKUP -> COMPLETED";
    private static final String UNPAID_ORDER_MESSAGE = "No se puede avanzar un pedido sin pago confirmado";
    private static final Set<OrderStatus> ALLOWED_TARGET_STATUSES = Set.of(
            OrderStatus.PREPARING, OrderStatus.READY_FOR_PICKUP, OrderStatus.COMPLETED);

    private final OrderRepository orderRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final PaymentRepository paymentRepository;
    private final CustomerRepository customerRepository;
    private final OrderReferenceValidator orderReferenceValidator;
    private final TransactionalOperator transactionalOperator;

    @Override
    public Flux<OrderWithDetailsDTO> findAllWithDetails() {
        return orderRepository.findAll()
                .flatMap(order -> Mono.zip(
                        Mono.just(order),
                        orderDetailRepository.findByOrderId(order.getOrderId()).collectList()
                ).map(tuple -> OrderWithDetailsDTO.from(tuple.getT1(), tuple.getT2())));
    }

    @Override
    public Mono<OrderWithDetailsDTO> findByIdWithDetails(Integer id) {
        return orderRepository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Order no encontrado con id: " + id)))
                .flatMap(this::findOrderWithDetails);
    }

    @Override
    public Flux<OrderWithDetailsDTO> findByCustomerEmail(String email) {
        return customerRepository.findByEmailIgnoreCase(email)
                .filter(customer -> Boolean.TRUE.equals(customer.getIsActive()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Customer no encontrado o inactivo")))
                .flatMapMany(customer -> orderRepository.findByCustomerId(String.valueOf(customer.getId()))
                        .concatMap(this::findOrderWithDetails));
    }

    @Override
    public Mono<OrderWithDetailsDTO> findByIdWithDetailsForCustomer(Integer id, String email) {
        return customerRepository.findByEmailIgnoreCase(email)
                .filter(customer -> Boolean.TRUE.equals(customer.getIsActive()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Customer no encontrado o inactivo")))
                .flatMap(customer -> orderRepository.findById(id)
                        .filter(order -> String.valueOf(customer.getId()).equals(order.getCustomerId()))
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                "Order no encontrado con id: " + id)))
                        .flatMap(this::findOrderWithDetails));
    }

    private Mono<OrderWithDetailsDTO> findOrderWithDetails(Order order) {
        return orderDetailRepository.findByOrderId(order.getOrderId())
                .collectList()
                .map(details -> OrderWithDetailsDTO.from(order, details));
    }

    @Override
    public Mono<OrderWithDetailsDTO> create(CreateOrderRequest req) {
        return createOrder(req).as(transactionalOperator::transactional);
    }

    @Override
    public Mono<List<OrderWithDetailsDTO>> createBatch(List<CreateOrderRequest> requests) {
        return Flux.fromIterable(requests)
                .concatMap(this::createOrder)
                .collectList()
                .as(transactionalOperator::transactional);
    }

    private Mono<OrderWithDetailsDTO> createOrder(CreateOrderRequest req) {
        return validateCreateOrderRequest(req)
                .then(Mono.defer(() -> saveOrder(buildOrder(req, LocalDateTime.now()), req.getItems())));
    }

    private Order buildOrder(CreateOrderRequest req, LocalDateTime now) {
        return Order.builder()
                .orderDate(req.getOrderDate())
                .status(req.getStatus())
                .deliveryType(req.getDeliveryType())
                .deliveryAddress(req.getDeliveryAddress())
                .deliveryDate(req.getDeliveryDate())
                .totalAmount(calculateTotal(req.getItems()))
                .storeId(req.getStoreId())
                .customerId(req.getCustomerId())
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private Mono<OrderWithDetailsDTO> saveOrder(Order order, List<OrderItemDTO> items) {
        return orderRepository.save(order)
                .flatMap(savedOrder -> saveOrderDetails(savedOrder, items));
    }

    private Mono<OrderWithDetailsDTO> saveOrderDetails(Order order, List<OrderItemDTO> items) {
        return Flux.fromIterable(items)
                .map(item -> mapToOrderDetail(item, order.getOrderId()))
                .flatMap(orderDetailRepository::save)
                .collectList()
                .map(details -> OrderWithDetailsDTO.from(order, details));
    }

    @Override
    public Mono<OrderWithDetailsDTO> update(Integer id, UpdateOrderRequest req) {
        return orderRepository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Order no encontrado con id: " + id)))
                .flatMap(existingOrder -> validateUpdateOrderRequest(req)
                        .then(Mono.defer(() -> updateOrder(existingOrder, req)))
                );
    }

    private Mono<OrderWithDetailsDTO> updateOrder(Order order, UpdateOrderRequest req) {
        applyOrderUpdates(order, req);
        return transactionalOperator.transactional(
                orderRepository.save(order)
                        .flatMap(savedOrder -> replaceOrderDetails(savedOrder, req.getItems())));
    }

    private void applyOrderUpdates(Order order, UpdateOrderRequest req) {
        order.setOrderDate(req.getOrderDate());
        order.setDeliveryType(req.getDeliveryType());
        order.setDeliveryAddress(req.getDeliveryAddress());
        order.setDeliveryDate(req.getDeliveryDate());
        order.setTotalAmount(calculateTotal(req.getItems()));
        order.setStoreId(req.getStoreId());
        order.setCustomerId(req.getCustomerId());
        order.setUpdatedAt(LocalDateTime.now());
    }

    private Mono<OrderWithDetailsDTO> replaceOrderDetails(Order order, List<OrderItemDTO> items) {
        return orderDetailRepository.deleteByOrderId(order.getOrderId())
                .then(saveOrderDetails(order, items));
    }

    @Override
    public Mono<OrderWithDetailsDTO> updateStatus(Integer id, StatusUpdateRequest req) {
        return parseNextStatus(req.status())
                .flatMap(nextStatus -> findOrderForStatusUpdate(id)
                        .flatMap(order -> transitionOrderStatus(order, nextStatus)));
    }

    private Mono<OrderStatus> parseNextStatus(String status) {
        return Mono.fromCallable(() -> EnumValueParser.parse(
                        status, OrderStatus.class, "status debe ser uno de: " + List.of(OrderStatus.values())))
                .flatMap(nextStatus -> ALLOWED_TARGET_STATUSES.contains(nextStatus)
                        ? Mono.just(nextStatus)
                        : Mono.error(new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "Solo puedes cambiar el pedido a PREPARING, READY_FOR_PICKUP o COMPLETED")));
    }

    private Mono<Order> findOrderForStatusUpdate(Integer id) {
        return orderRepository.findById(id)
                .switchIfEmpty(Mono.error(
                        new ResourceNotFoundException("Order no encontrado con id: " + id)));
    }

    private Mono<OrderWithDetailsDTO> transitionOrderStatus(Order order, OrderStatus nextStatus) {
        if (nextStatus.name().equals(order.getStatus())) {
            return findOrderWithDetails(order);
        }
        return Mono.fromCallable(() -> EnumValueParser.parse(
                        order.getStatus(), OrderStatus.class, HttpStatus.CONFLICT,
                        INVALID_CURRENT_ORDER_STATUS_MESSAGE))
                .flatMap(currentStatus -> validateStatusTransition(currentStatus, nextStatus))
                .then(confirmPayment(order))
                .then(saveOrderWithStatus(order, nextStatus));
    }

    private Mono<Void> validateStatusTransition(OrderStatus currentStatus, OrderStatus nextStatus) {
        boolean valid = switch (currentStatus) {
            case PAID -> nextStatus == OrderStatus.PREPARING;
            case PREPARING -> nextStatus == OrderStatus.READY_FOR_PICKUP;
            case READY_FOR_PICKUP -> nextStatus == OrderStatus.COMPLETED;
            default -> false;
        };
        if (!valid) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, INVALID_ORDER_TRANSITION_MESSAGE));
        }
        return Mono.empty();
    }

    private Mono<Void> confirmPayment(Order order) {
        return paymentRepository.existsByOrderIdAndPaymentStatus(order.getOrderId(), PAYMENT_STATUS_PAID)
                .flatMap(isPaid -> {
                    if (!isPaid) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT, UNPAID_ORDER_MESSAGE));
                    }
                    return Mono.empty();
                });
    }

    private Mono<OrderWithDetailsDTO> saveOrderWithStatus(Order order, OrderStatus nextStatus) {
        order.setStatus(nextStatus.name());
        order.setUpdatedAt(LocalDateTime.now());
        return orderRepository.save(order).flatMap(this::findOrderWithDetails);
    }

    private Mono<Void> validateCreateOrderRequest(CreateOrderRequest req) {
        return validateOrderStatus(req.getStatus())
                .then(validateDeliveryType(req.getDeliveryType()))
                .then(validateCustomerExists(req.getCustomerId()))
                .then(orderReferenceValidator.validateStoreAndProducts(
                        req.getStoreId(),
                        req.getItems() == null ? null
                                : req.getItems().stream().map(OrderItemDTO::getProductId).toList(),
                        "Debe registrar al menos un item en el pedido"));
    }

    private Mono<Void> validateOrderStatus(String status) {
        return Mono.fromCallable(() -> EnumValueParser.parse(
                status, OrderStatus.class, INVALID_ORDER_STATUS_MESSAGE)).then();
    }

    private Mono<Void> validateUpdateOrderRequest(UpdateOrderRequest req) {
        return validateDeliveryType(req.getDeliveryType())
                .then(validateCustomerExists(req.getCustomerId()))
                .then(orderReferenceValidator.validateStoreAndProducts(
                        req.getStoreId(),
                        req.getItems() == null ? null
                                : req.getItems().stream().map(OrderItemDTO::getProductId).toList(),
                        "Debe registrar al menos un item en el pedido"));
    }

    private Mono<Void> validateDeliveryType(String deliveryType) {
        String allowedDeliveryType = OrderDeliveryType.PICKUP.value();
        if (!allowedDeliveryType.equals(deliveryType)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "deliveryType solo puede ser '" + allowedDeliveryType + "'"));
        }
        return Mono.empty();
    }

    private Mono<Void> validateCustomerExists(String customerId) {
        Long id;
        try {
            id = Long.valueOf(customerId);
        } catch (NumberFormatException | NullPointerException ex) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "customerId debe ser un número entero válido"));
        }
        return customerRepository.existsById(id)
                .filter(Boolean::booleanValue)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Customer no existe con id: " + customerId)))
                .then();
    }

    private OrderDetail mapToOrderDetail(OrderItemDTO item, Integer orderId) {
        return OrderDetail.builder()
                .quantity(item.getQuantity())
                .unitPrice(item.getUnitPrice())
                .productId(item.getProductId())
                .orderId(orderId)
                .build();
    }

    private BigDecimal calculateTotal(List<OrderItemDTO> items) {
        return items.stream()
                .map(item -> item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
