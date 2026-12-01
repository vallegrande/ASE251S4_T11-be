package pe.edu.vallegrande.agrimarket.rest;

import pe.edu.vallegrande.agrimarket.util.ResponseEntitySupport;
import pe.edu.vallegrande.agrimarket.dto.BulkImportResult;
import pe.edu.vallegrande.agrimarket.dto.ProductPublicationRequest;
import pe.edu.vallegrande.agrimarket.model.mongo.Product;
import pe.edu.vallegrande.agrimarket.service.ProductService;
import pe.edu.vallegrande.agrimarket.util.FileDownloadResponse;
import pe.edu.vallegrande.agrimarket.util.FilePartContentReader;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.*;
import org.springframework.validation.annotation.Validated;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/products")
@Validated
public class ProductRest {

    private static final String PRODUCT_FILENAME = "productos";

    private final ProductService productService;

    public ProductRest(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public Flux<Product> findAll() {
        return productService.findAll();
    }

    @GetMapping("/status/{isActive}")
    public Flux<Product> findByStatus(@PathVariable Boolean isActive) {
        return productService.findByStatus(isActive);
    }

    @GetMapping("/{id}")
    public Mono<ResponseEntity<Product>> findById(@PathVariable Long id) {
        return productService.findById(id)
                .map(ResponseEntity::ok)
                .switchIfEmpty(ResponseEntitySupport.notFound());
    }

    @PostMapping
    public Mono<Product> create(@Valid @RequestBody Product product) {
        return productService.create(product);
    }

    @PutMapping("/{id}")
    public Mono<Product> update(@PathVariable Long id, @Valid @RequestBody Product product) {
        return productService.update(id, product);
    }

    @PatchMapping("/{id}/delete")
    public Mono<ResponseEntity<Product>> logicalDelete(@PathVariable Long id) {
        return productService.logicalDelete(id)
                .map(ResponseEntity::ok)
                .switchIfEmpty(ResponseEntitySupport.notFound());
    }

    @PatchMapping("/{id}/restore")
    public Mono<ResponseEntity<Product>> restore(@PathVariable Long id) {
        return productService.restore(id)
                .map(ResponseEntity::ok)
                .switchIfEmpty(ResponseEntitySupport.notFound());
    }

    @PatchMapping("/{id}/publication")
    public Mono<Product> updateOnlinePublication(
            @PathVariable Long id,
            @Valid @RequestBody ProductPublicationRequest request) {
        return productService.updateOnlinePublication(id, request.getIsPublishedOnline());
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Mono<BulkImportResult> importProducts(@RequestPart("file") FilePart file) {
        return FilePartContentReader.readBytes(file)
                .flatMap(content -> productService.importProducts(content, file.filename()));
    }

    @GetMapping("/export/excel")
    public Mono<ResponseEntity<Resource>> exportExcel() {
        return productService.exportProductsExcel()
                .map(bytes -> FileDownloadResponse.excel(bytes, PRODUCT_FILENAME));
    }

    @GetMapping("/export/pdf")
    public Mono<ResponseEntity<Resource>> exportPdf() {
        return productService.exportProductsPdf()
                .map(bytes -> FileDownloadResponse.pdf(bytes, PRODUCT_FILENAME));
    }
}
