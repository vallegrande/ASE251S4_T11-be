package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.dto.CheckoutResponse;
import pe.edu.vallegrande.agrimarket.dto.OrderWithDetailsDTO;
import pe.edu.vallegrande.agrimarket.dto.PaymentResponse;
import pe.edu.vallegrande.agrimarket.model.mongo.Cart;
import pe.edu.vallegrande.agrimarket.model.mongo.CartItem;
import pe.edu.vallegrande.agrimarket.model.mongo.Customer;
import pe.edu.vallegrande.agrimarket.model.sql.Order;
import pe.edu.vallegrande.agrimarket.model.sql.OrderDeliveryType;
import pe.edu.vallegrande.agrimarket.model.sql.OrderDetail;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderDetailRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CheckoutOrderService {

    private static final String PENDING_ORDER_STATUS = "PENDING_PAYMENT";

    private final OrderRepository orderRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final PaymentRepository paymentRepository;

    public Mono<CheckoutOrder> createPendingOrder(
            Customer customer, Cart cart, Integer storeId, LocalDateTime createdAt) {
        Order order = buildPendingOrder(customer, cart, storeId, createdAt);
        return orderRepository.save(order)
                .flatMap(savedOrder -> saveOrderDetails(savedOrder, cart.getItems()));
    }

    public Mono<CheckoutResponse> findResponseByCheckoutKey(String checkoutKey) {
        return orderRepository.findByCheckoutKey(checkoutKey)
                .flatMap(this::buildCheckoutResponse);
    }

    private Order buildPendingOrder(Customer customer, Cart cart, Integer storeId, LocalDateTime createdAt) {
        return Order.builder()
                .orderDate(createdAt)
                .status(PENDING_ORDER_STATUS)
                .deliveryType(OrderDeliveryType.PICKUP.value())
                .totalAmount(cart.getTotalAmount())
                .storeId(storeId)
                .customerId(String.valueOf(customer.getId()))
                .checkoutKey(cart.getId())
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .build();
    }

    private Mono<CheckoutOrder> saveOrderDetails(Order order, List<CartItem> items) {
        return Flux.fromIterable(items)
                .concatMap(item -> orderDetailRepository.save(buildOrderDetail(order, item)))
                .collectList()
                .map(details -> new CheckoutOrder(order, OrderWithDetailsDTO.from(order, details)));
    }

    private OrderDetail buildOrderDetail(Order order, CartItem item) {
        return OrderDetail.builder()
                .quantity(item.getQuantity())
                .unitPrice(item.getUnitPrice())
                .productId(item.getProductId())
                .orderId(order.getOrderId())
                .build();
    }

    private Mono<CheckoutResponse> buildCheckoutResponse(Order order) {
        return orderDetailRepository.findByOrderId(order.getOrderId())
                .collectList()
                .map(details -> OrderWithDetailsDTO.from(order, details))
                .flatMap(orderResponse -> paymentRepository.findByOrderId(order.getOrderId())
                        .map(payment -> new CheckoutResponse(orderResponse, PaymentResponse.from(payment)))
                        .switchIfEmpty(Mono.just(new CheckoutResponse(orderResponse, null))));
    }
}
