package pe.edu.vallegrande.agrimarket.util;

import org.springframework.http.ResponseEntity;
import reactor.core.publisher.Mono;

public final class ResponseEntitySupport {

    private ResponseEntitySupport() {
    }

    public static <T> Mono<ResponseEntity<T>> notFound() {
        return Mono.just(ResponseEntity.<T>notFound().build());
    }
}
