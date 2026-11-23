package pe.edu.vallegrande.agrimarket.service.impl;

import pe.edu.vallegrande.agrimarket.dto.CheckoutResponse;
import pe.edu.vallegrande.agrimarket.model.mongo.Cart;
import pe.edu.vallegrande.agrimarket.model.mongo.CartItem;
import pe.edu.vallegrande.agrimarket.model.mongo.Customer;
import pe.edu.vallegrande.agrimarket.model.mongo.Product;
import pe.edu.vallegrande.agrimarket.repository.mongo.CartRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.CustomerRepository;
import pe.edu.vallegrande.agrimarket.repository.mongo.ProductRepository;
import pe.edu.vallegrande.agrimarket.service.CartService;
import pe.edu.vallegrande.agrimarket.service.CheckoutService;
import pe.edu.vallegrande.agrimarket.validation.ValidationLimits;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CartServiceImpl implements CartService {

    private static final int MIN_ITEM_QUANTITY = 1;
    private static final int MAX_ITEM_QUANTITY = 10_000;
    private static final int MIN_SESSION_TOKEN_LENGTH = 16;
    private static final String PROCESSING_CHECKOUT_STATE = "PROCESSING";
    private static final String OPEN_CART_STATE = "OPEN";

    private final CartRepository cartRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final CheckoutService checkoutService;

    @Override
    public Mono<Cart> getActiveCart(String email, String sessionToken) {
        if (email != null && !email.isBlank()) {
            return findCustomer(email).flatMap(customer -> cartRepository
                    .findByCustomerId(String.valueOf(customer.getId()))
                    .switchIfEmpty(Mono.defer(() -> createCart(String.valueOf(customer.getId()), null))));
        }
        if (sessionToken == null || sessionToken.isBlank()) {
            return createCart(null, UUID.randomUUID().toString());
        }
        if (!isValidSessionToken(sessionToken)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "sessionToken debe tener entre " + MIN_SESSION_TOKEN_LENGTH + " y "
                            + ValidationLimits.MAX_SESSION_TOKEN_LENGTH + " caracteres"));
        }
        return cartRepository.findBySessionToken(sessionToken)
                .switchIfEmpty(Mono.defer(() -> createCart(null, sessionToken)));
    }

    @Override
    public Mono<Cart> addItem(String email, String sessionToken, String productId, Integer quantity) {
        if (!isValidQuantity(quantity)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "quantity debe estar entre " + MIN_ITEM_QUANTITY
                            + " y " + MAX_ITEM_QUANTITY));
        }
        return findOrCreateActiveCart(email, sessionToken)
                .flatMap(cart -> findActiveProduct(productId)
                        .flatMap(product -> addProductToCart(cart, product, productId, quantity)));
    }

    private Mono<Cart> addProductToCart(Cart cart, Product product, String productId, Integer quantity) {
        ensureCartIsOpen(cart);
        addOrUpdateCartItem(cart, product, productId, quantity);
        return saveUpdatedCart(cart);
    }

    private void addOrUpdateCartItem(Cart cart, Product product, String productId, Integer quantity) {
        CartItem existing = cart.getItems().stream()
                .filter(item -> item.getProductId().equals(productId))
                .findFirst().orElse(null);
        if (existing == null) {
            existing = CartItem.builder()
                    .productId(productId)
                    .productName(product.getName())
                    .unitPrice(product.getBasePrice())
                    .quantity(quantity)
                    .build();
            cart.getItems().add(existing);
        } else {
            updateExistingCartItem(existing, product, quantity);
        }
    }

    private Mono<Cart> saveUpdatedCart(Cart cart) {
        updateCartTotals(cart);
        return cartRepository.save(cart);
    }

    private void updateExistingCartItem(CartItem item, Product product, Integer quantity) {
        if ((long) item.getQuantity() + quantity > MAX_ITEM_QUANTITY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La cantidad del producto supera el máximo permitido");
        }
        item.setQuantity(item.getQuantity() + quantity);
        item.setProductName(product.getName());
        item.setUnitPrice(product.getBasePrice());
    }

    @Override
    public Mono<Cart> updateItem(String email, String sessionToken, String productId, Integer quantity) {
        if (!isValidQuantity(quantity)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "quantity debe estar entre " + MIN_ITEM_QUANTITY
                            + " y " + MAX_ITEM_QUANTITY));
        }
        return findOrCreateActiveCart(email, sessionToken)
                .flatMap(cart -> {
                    ensureCartIsOpen(cart);
                    CartItem item = cart.getItems().stream()
                            .filter(cartItem -> cartItem.getProductId().equals(productId))
                            .findFirst()
                            .orElseThrow(() -> new ResponseStatusException(
                                    HttpStatus.NOT_FOUND, "El producto no está en el carrito"));
                    item.setQuantity(quantity);
                    updateCartTotals(cart);
                    return cartRepository.save(cart);
                });
    }

    @Override
    public Mono<Cart> removeItem(String email, String sessionToken, String productId) {
        return findOrCreateActiveCart(email, sessionToken)
                .flatMap(cart -> {
                    ensureCartIsOpen(cart);
                    boolean removed = cart.getItems().removeIf(item -> item.getProductId().equals(productId));
                    if (!removed) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.NOT_FOUND, "El producto no está en el carrito"));
                    }
                    updateCartTotals(cart);
                    return cartRepository.save(cart);
                });
    }

    @Override
    public Mono<Void> mergeGuestCart(String sessionToken, String customerId) {
        return cartRepository.findBySessionToken(sessionToken)
                .flatMap(guestCart -> cartRepository.findByCustomerId(customerId)
                        .flatMap(customerCart -> mergeIntoCustomerCart(guestCart, customerCart))
                        .switchIfEmpty(Mono.defer(() -> attachGuestCart(guestCart, customerId))))
                .then();
    }

    private Mono<Boolean> mergeIntoCustomerCart(Cart guestCart, Cart customerCart) {
        if (guestCart.getId().equals(customerCart.getId())) {
            return unlinkGuestSession(guestCart);
        }
        mergeGuestItems(guestCart, customerCart);
        updateCartTotals(customerCart);
        return cartRepository.save(customerCart)
                .then(cartRepository.delete(guestCart))
                .thenReturn(Boolean.TRUE);
    }

    private Mono<Boolean> unlinkGuestSession(Cart guestCart) {
        guestCart.setSessionToken(null);
        guestCart.setUpdatedAt(LocalDateTime.now());
        return cartRepository.save(guestCart).thenReturn(Boolean.TRUE);
    }

    private void mergeGuestItems(Cart guestCart, Cart customerCart) {
        for (CartItem guestItem : guestCart.getItems()) {
            CartItem existing = customerCart.getItems().stream()
                    .filter(item -> item.getProductId().equals(guestItem.getProductId()))
                    .findFirst().orElse(null);
            if (existing == null) {
                customerCart.getItems().add(guestItem);
            } else {
                mergeCartItem(existing, guestItem);
            }
        }
    }

    private void mergeCartItem(CartItem existing, CartItem guestItem) {
        existing.setQuantity(existing.getQuantity() + guestItem.getQuantity());
        existing.setSubtotal(existing.getUnitPrice()
                .multiply(BigDecimal.valueOf(existing.getQuantity())));
    }

    private Mono<Boolean> attachGuestCart(Cart guestCart, String customerId) {
        guestCart.setCustomerId(customerId);
        guestCart.setSessionToken(null);
        guestCart.setUpdatedAt(LocalDateTime.now());
        return cartRepository.save(guestCart).thenReturn(Boolean.TRUE);
    }

    @Override
    public Mono<CheckoutResponse> checkout(String email, Integer storeId, String paymentMethod) {
        return checkoutService.checkout(email, storeId, paymentMethod);
    }

    private void ensureCartIsOpen(Cart cart) {
        if (PROCESSING_CHECKOUT_STATE.equals(cart.getCheckoutState())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El carrito está en proceso de checkout");
        }
    }

    private boolean isValidQuantity(Integer quantity) {
        return quantity != null
                && quantity >= MIN_ITEM_QUANTITY
                && quantity <= MAX_ITEM_QUANTITY;
    }

    private Mono<Customer> findCustomer(String email) {
        return customerRepository.findByEmailIgnoreCase(email)
                .filter(customer -> Boolean.TRUE.equals(customer.getIsActive()))
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Customer no encontrado o inactivo")));
    }

    private Mono<Cart> findOrCreateActiveCart(String email, String sessionToken) {
        if (email != null && !email.isBlank()) {
            return findCustomer(email).flatMap(customer -> cartRepository
                    .findByCustomerId(String.valueOf(customer.getId()))
                    .switchIfEmpty(Mono.defer(() -> createCart(String.valueOf(customer.getId()), null))));
        }
        if (!isValidSessionToken(sessionToken)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Envía el token del carrito en el header X-Session-Token"));
        }
        return cartRepository.findBySessionToken(sessionToken)
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "No existe un carrito para ese X-Session-Token")));
    }

    private boolean isValidSessionToken(String sessionToken) {
        return sessionToken != null
                && sessionToken.length() >= MIN_SESSION_TOKEN_LENGTH
                && sessionToken.length() <= ValidationLimits.MAX_SESSION_TOKEN_LENGTH;
    }

    private Mono<Product> findActiveProduct(String productId) {
        try {
            long id = Long.parseLong(productId);
            return productRepository.findById(id)
                    .filter(product -> Boolean.TRUE.equals(product.getIsActive()))
                    .switchIfEmpty(Mono.error(new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Producto no encontrado o inactivo: " + productId)));
        } catch (NumberFormatException exception) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "productId inválido: " + productId));
        }
    }

    private Mono<Cart> createCart(String customerId, String sessionToken) {
        LocalDateTime now = LocalDateTime.now();
        Cart cart = Cart.builder()
                .customerId(customerId)
                .sessionToken(sessionToken)
                .items(new ArrayList<>())
                .totalAmount(BigDecimal.ZERO)
                .checkoutState(OPEN_CART_STATE)
                .checkoutStartedAt(null)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return cartRepository.save(cart);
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
