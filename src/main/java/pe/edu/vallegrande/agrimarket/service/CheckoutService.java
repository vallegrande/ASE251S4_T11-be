package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.dto.CheckoutResponse;
import pe.edu.vallegrande.agrimarket.dto.OrderWithDetailsDTO;
import pe.edu.vallegrande.agrimarket.dto.PaymentResponse;
import pe.edu.vallegrande.agrimarket.model.mongo.Cart;
import pe.edu.vallegrande.agrimarket.model.mongo.CartItem;
import pe.edu.vallegrande.agrimarket.model.mongo.Customer;
import pe.edu.vallegrande.agrimarket.model.mongo.Product;
import pe.edu.vallegrande.agrimarket.model.sql.Order;
import pe.edu.vallegrande.agrimarket.model.sql.OrderDetail;
import pe.edu.vallegrande.agrimarket.repository.mongo.CartRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.CustomerRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.ProductRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderDetailRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.OrderRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PaymentRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.StoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CheckoutService {

    private static final int CHECKOUT_LEASE_MINUTES = 2;
    private static final String PENDING_ORDER_STATUS = "PENDING_PAYMENT";
    private static final String PROCESSING_CHECKOUT_STATE = "PROCESSING";
    private static final String OPEN_CART_STATE = "OPEN";
    private static final String PICKUP_DELIVERY_TYPE = "recogida";

    private final CartRepository cartRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final InventoryService inventoryService;
    private final StoreRepository storeRepository;
    private final OrderRepository orderRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final PaymentRepository paymentRepository;
    private final ReactiveMongoTemplate mongoTemplate;
    private final TransactionalOperator transactionalOperator;
    private final SimulatedPaymentService simulatedPaymentService;

    public Mono<CheckoutResponse> checkout(String email, Integer storeId, String paymentMethod) {
        if (!simulatedPaymentService.supports(paymentMethod)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Método de pago no soportado"));
        }
        return findCustomer(email)
                .flatMap(customer -> findActiveStore(storeId)
                        .then(findCustomerCart(customer))
                        .flatMap(cart -> checkout(customer, cart, storeId, paymentMethod)));
    }

    private Mono<Void> findActiveStore(Integer storeId) {
        return storeRepository.existsByStoreIdAndIsActiveTrue(storeId)
                .filter(Boolean::booleanValue)
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "La tienda indicada no existe o no está disponible")))
                .then();
    }

    private Mono<Cart> findCustomerCart(Customer customer) {
        return cartRepository.findByCustomerId(String.valueOf(customer.getId()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "No hay un carrito activo")));
    }

    private Mono<CheckoutResponse> checkout(
            Customer customer, Cart cart, Integer storeId, String paymentMethod) {
        if (cart.getItems() == null || cart.getItems().isEmpty()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "El carrito está vacío"));
        }
        return orderRepository.findByCheckoutKey(cart.getId())
                .flatMap(order -> findCheckoutResponse(order)
                        .flatMap(result -> cartRepository.deleteById(cart.getId()).thenReturn(result)))
                .switchIfEmpty(Mono.defer(() -> prepareCheckout(customer, cart, storeId, paymentMethod)));
    }

    private Mono<CheckoutResponse> prepareCheckout(
            Customer customer, Cart cart, Integer storeId, String paymentMethod) {
        return refreshAndValidateProducts(cart)
                .then(validateStock(cart.getItems(), storeId))
                .then(reserveCartForCheckout(cart.getId(), cart.getVersion()))
                .then(Mono.defer(() -> createOrderAndPayment(customer, cart, storeId, paymentMethod)));
    }

    private Mono<CheckoutResponse> createOrderAndPayment(
            Customer customer, Cart cart, Integer storeId, String paymentMethod) {
        LocalDateTime now = LocalDateTime.now();
        Order order = buildPendingOrder(customer, cart, storeId, now);
        return transactionalOperator.transactional(
                        saveOrderDetailsAndPayment(order, cart, storeId, paymentMethod, now))
                .onErrorResume(error -> recoverFailedCheckout(cart, error))
                .flatMap(response -> cartRepository.deleteById(cart.getId()).thenReturn(response));
    }

    private Order buildPendingOrder(Customer customer, Cart cart, Integer storeId, LocalDateTime now) {
        return Order.builder()
                .orderDate(now)
                .status(PENDING_ORDER_STATUS)
                .deliveryType(PICKUP_DELIVERY_TYPE)
                .totalAmount(cart.getTotalAmount())
                .storeId(storeId)
                .customerId(String.valueOf(customer.getId()))
                .checkoutKey(cart.getId())
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private Mono<CheckoutResponse> saveOrderDetailsAndPayment(
            Order order, Cart cart, Integer storeId, String paymentMethod, LocalDateTime now) {
        return orderRepository.save(order)
                .flatMap(savedOrder -> saveOrderDetails(savedOrder, cart, storeId, paymentMethod, now));
    }

    private Mono<CheckoutResponse> saveOrderDetails(
            Order order, Cart cart, Integer storeId, String paymentMethod, LocalDateTime now) {
        return Flux.fromIterable(cart.getItems())
                .concatMap(item -> orderDetailRepository.save(buildOrderDetail(order, item)))
                .collectList()
                .flatMap(details -> decreaseInventory(cart, storeId)
                        .then(simulatedPaymentService.createPendingPayment(order, paymentMethod, now))
                        .map(payment -> new CheckoutResponse(
                                OrderWithDetailsDTO.from(order, details), PaymentResponse.from(payment))));
    }

    private OrderDetail buildOrderDetail(Order order, CartItem item) {
        return OrderDetail.builder()
                .quantity(item.getQuantity())
                .unitPrice(item.getUnitPrice())
                .productId(item.getProductId())
                .orderId(order.getOrderId())
                .build();
    }

    private Mono<Void> decreaseInventory(Cart cart, Integer storeId) {
        return Flux.fromIterable(cart.getItems())
                .concatMap(item -> inventoryService.decreaseStock(
                        item.getProductId(), storeId, item.getQuantity()))
                .then();
    }

    private Mono<CheckoutResponse> recoverFailedCheckout(Cart cart, Throwable error) {
        return orderRepository.findByCheckoutKey(cart.getId())
                .flatMap(this::findCheckoutResponse)
                .switchIfEmpty(Mono.defer(() -> reopenCart(cart.getId()).then(Mono.error(error))));
    }

    private Mono<CheckoutResponse> findCheckoutResponse(Order order) {
        return findOrderWithDetails(order)
                .flatMap(orderDTO -> paymentRepository.findByOrderId(order.getOrderId())
                        .map(payment -> new CheckoutResponse(orderDTO, PaymentResponse.from(payment)))
                        .switchIfEmpty(Mono.just(new CheckoutResponse(orderDTO, null))));
    }

    private Mono<Void> refreshAndValidateProducts(Cart cart) {
        List<CartItem> items = cart.getItems();
        List<Long> productIds;
        try {
            productIds = parseProductIds(items);
        } catch (NumberFormatException exception) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El carrito contiene un productId inválido"));
        }
        return productRepository.findAllById(productIds.stream().distinct().toList())
                .collectMap(Product::getId)
                .flatMap(products -> updateCartFromProducts(cart, items, productIds, products));
    }

    private List<Long> parseProductIds(List<CartItem> items) {
        List<Long> productIds = new ArrayList<>();
        for (CartItem item : items) {
            productIds.add(Long.valueOf(item.getProductId()));
        }
        return productIds;
    }

    private Mono<Void> updateCartFromProducts(
            Cart cart, List<CartItem> items, List<Long> productIds, Map<Long, Product> products) {
        long distinctProductCount = productIds.stream().distinct().count();
        if (products.size() != distinctProductCount) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Uno o más productos del carrito ya no existen"));
        }
        for (CartItem item : items) {
            Product product = products.get(Long.valueOf(item.getProductId()));
            if (!Boolean.TRUE.equals(product.getIsActive())) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "El producto no está disponible: " + item.getProductId()));
            }
            item.setProductName(product.getName());
            item.setUnitPrice(product.getBasePrice());
        }
        updateCartTotals(cart);
        return Mono.empty();
    }

    private Mono<Cart> reserveCartForCheckout(String cartId, Long expectedVersion) {
        LocalDateTime leaseExpiredAt = LocalDateTime.now().minusMinutes(CHECKOUT_LEASE_MINUTES);
        Query query = Query.query(new Criteria().andOperator(
                Criteria.where("_id").is(cartId),
                Criteria.where("version").is(expectedVersion),
                new Criteria().orOperator(
                        Criteria.where("checkoutState").ne(PROCESSING_CHECKOUT_STATE),
                        Criteria.where("checkoutStartedAt").lt(leaseExpiredAt))));
        return mongoTemplate.findAndModify(
                        query,
                        new Update()
                                .set("checkoutState", PROCESSING_CHECKOUT_STATE)
                                .set("checkoutStartedAt", LocalDateTime.now())
                                .set("updatedAt", LocalDateTime.now())
                                .inc("version", 1),
                        FindAndModifyOptions.options().returnNew(true),
                        Cart.class)
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT, "El checkout de este carrito ya está en proceso; reintente")));
    }

    private Mono<Void> reopenCart(String cartId) {
        Query query = Query.query(Criteria.where("_id").is(cartId)
                .and("checkoutState").is(PROCESSING_CHECKOUT_STATE));
        return mongoTemplate.updateFirst(query,
                new Update().set("checkoutState", OPEN_CART_STATE)
                        .unset("checkoutStartedAt")
                        .set("updatedAt", LocalDateTime.now())
                        .inc("version", 1),
                Cart.class).then();
    }

    private Mono<OrderWithDetailsDTO> findOrderWithDetails(Order order) {
        return orderDetailRepository.findByOrderId(order.getOrderId())
                .collectList()
                .map(details -> OrderWithDetailsDTO.from(order, details));
    }

    private Mono<Void> validateStock(List<CartItem> items, Integer storeId) {
        return Flux.fromIterable(items)
                .concatMap(item -> inventoryService.hasStock(item.getProductId(), storeId, item.getQuantity())
                        .flatMap(hasStock -> hasStock
                                ? Mono.empty()
                                : Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                        "Stock insuficiente para el producto " + item.getProductId()))))
                .then();
    }

    private Mono<Customer> findCustomer(String email) {
        return customerRepository.findByEmailIgnoreCase(email)
                .filter(customer -> Boolean.TRUE.equals(customer.getIsActive()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Customer no encontrado o inactivo")));
    }

    private void updateCartTotals(Cart cart) {
        BigDecimal total = BigDecimal.ZERO;
        for (CartItem item : cart.getItems()) {
            BigDecimal subtotal = item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
            item.setSubtotal(subtotal);
            total = total.add(subtotal);
        }
        cart.setTotalAmount(total);
        cart.setUpdatedAt(LocalDateTime.now());
    }
}
