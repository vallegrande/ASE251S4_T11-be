package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.model.mongo.Cart;
import pe.edu.vallegrande.agrimarket.model.mongo.CartItem;
import pe.edu.vallegrande.agrimarket.model.mongo.Product;
import pe.edu.vallegrande.agrimarket.repository.mongo.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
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
public class CheckoutInventoryService {

    private final ProductRepository productRepository;
    private final InventoryService inventoryService;

    public Mono<Void> refreshAndValidateProducts(Cart cart) {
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

    public Mono<Void> validateStock(List<CartItem> items, Integer storeId) {
        return Flux.fromIterable(items)
                .concatMap(item -> inventoryService.hasStock(item.getProductId(), storeId, item.getQuantity())
                        .flatMap(hasStock -> hasStock
                                ? Mono.empty()
                                : Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                        "Stock insuficiente para el producto " + item.getProductId()))))
                .then();
    }

    public Mono<Void> decreaseInventory(Cart cart, Integer storeId) {
        return Flux.fromIterable(cart.getItems())
                .concatMap(item -> inventoryService.decreaseStock(
                        item.getProductId(), storeId, item.getQuantity()))
                .then();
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
