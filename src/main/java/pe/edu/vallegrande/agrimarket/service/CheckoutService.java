package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.dto.CheckoutResponse;
import pe.edu.vallegrande.agrimarket.dto.PaymentResponse;
import pe.edu.vallegrande.agrimarket.model.mongo.Cart;
import pe.edu.vallegrande.agrimarket.model.mongo.Customer;
import pe.edu.vallegrande.agrimarket.repository.mongo.CartRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.CustomerRepository;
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
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class CheckoutService {

    private static final int CHECKOUT_LEASE_MINUTES = 2;
    private static final String PROCESSING_CHECKOUT_STATE = "PROCESSING";
    private static final String OPEN_CART_STATE = "OPEN";

    private final CartRepository cartRepository;
    private final CustomerRepository customerRepository;
    private final StoreRepository storeRepository;
    private final ReactiveMongoTemplate mongoTemplate;
    private final TransactionalOperator transactionalOperator;
    private final CheckoutOrderService checkoutOrderService;
    private final CheckoutInventoryService checkoutInventoryService;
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

    private Mono<CheckoutResponse> checkout(
            Customer customer, Cart cart, Integer storeId, String paymentMethod) {
        if (cart.getItems() == null || cart.getItems().isEmpty()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "El carrito está vacío"));
        }
        return checkoutOrderService.findResponseByCheckoutKey(cart.getId())
                .flatMap(response -> cartRepository.deleteById(cart.getId()).thenReturn(response))
                .switchIfEmpty(Mono.defer(() -> prepareCheckout(customer, cart, storeId, paymentMethod)));
    }

    private Mono<CheckoutResponse> prepareCheckout(
            Customer customer, Cart cart, Integer storeId, String paymentMethod) {
        return checkoutInventoryService.refreshAndValidateProducts(cart)
                .then(checkoutInventoryService.validateStock(cart.getItems(), storeId))
                .then(reserveCartForCheckout(cart.getId(), cart.getVersion()))
                .then(Mono.defer(() -> createOrderAndPayment(customer, cart, storeId, paymentMethod)));
    }

    private Mono<CheckoutResponse> createOrderAndPayment(
            Customer customer, Cart cart, Integer storeId, String paymentMethod) {
        LocalDateTime createdAt = LocalDateTime.now();
        return transactionalOperator.transactional(
                        checkoutOrderService.createPendingOrder(customer, cart, storeId, createdAt)
                                .flatMap(checkoutOrder -> checkoutInventoryService.decreaseInventory(cart, storeId)
                                        .then(simulatedPaymentService.createPendingPayment(
                                                checkoutOrder.order(), paymentMethod, createdAt))
                                        .map(payment -> new CheckoutResponse(
                                                checkoutOrder.response(), PaymentResponse.from(payment)))))
                .onErrorResume(error -> recoverFailedCheckout(cart, error))
                .flatMap(response -> cartRepository.deleteById(cart.getId()).thenReturn(response));
    }

    private Mono<CheckoutResponse> recoverFailedCheckout(Cart cart, Throwable error) {
        return checkoutOrderService.findResponseByCheckoutKey(cart.getId())
                .switchIfEmpty(Mono.defer(() -> reopenCart(cart.getId()).then(Mono.error(error))));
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

    private Mono<Customer> findCustomer(String email) {
        return customerRepository.findByEmailIgnoreCase(email)
                .filter(customer -> Boolean.TRUE.equals(customer.getIsActive()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Customer no encontrado o inactivo")));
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
}
