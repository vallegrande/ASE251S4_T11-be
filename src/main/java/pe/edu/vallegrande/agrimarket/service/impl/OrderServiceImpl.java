package pe.edu.vallegrande.agrimarket.service.impl;

import pe.edu.vallegrande.agrimarket.service.EnumValueParser;
import pe.edu.vallegrande.agrimarket.service.OrderLifecycleService;
import pe.edu.vallegrande.agrimarket.service.OrderReferenceValidator;
import pe.edu.vallegrande.agrimarket.service.OrderService;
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

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final String INVALID_ORDER_STATUS_MESSAGE = "status no es válido para una orden";

    private final OrderRepository orderRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final CustomerRepository customerRepository;
    private final OrderReferenceValidator orderReferenceValidator;
    private final OrderLifecycleService orderLifecycleService;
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
                .then(Mono.defer(() -> persistNewOrder(req)));
    }

    private Mono<OrderWithDetailsDTO> persistNewOrder(CreateOrderRequest request) {
        Order order = buildOrder(request, LocalDateTime.now());
        return saveOrder(order, request.getItems());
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
        return orderLifecycleService.updateStatus(id, req);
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
        return orderReferenceValidator.validateNumericReferenceExists(
                customerId, "customerId", customerRepository::existsById, "Customer no existe con id: ");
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
