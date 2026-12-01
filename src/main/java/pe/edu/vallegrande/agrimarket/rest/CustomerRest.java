package pe.edu.vallegrande.agrimarket.rest;

import pe.edu.vallegrande.agrimarket.util.ResponseEntitySupport;
import pe.edu.vallegrande.agrimarket.dto.BulkImportResult;
import pe.edu.vallegrande.agrimarket.model.mongo.Customer;
import pe.edu.vallegrande.agrimarket.service.CustomerService;
import pe.edu.vallegrande.agrimarket.util.FileDownloadResponse;
import pe.edu.vallegrande.agrimarket.util.FilePartContentReader;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/customers")
public class CustomerRest {

    private static final String CUSTOMER_FILENAME = "clientes";
    private static final String ACTIVE_SUFFIX = "-activos";
    private static final String INACTIVE_SUFFIX = "-inactivos";

    private final CustomerService customerService;

    public CustomerRest(CustomerService customerService) {
        this.customerService = customerService;
    }

    @GetMapping
    public Flux<Customer> findAll() {
        return customerService.findAll();
    }

    @GetMapping("/status/{isActive}")
    public Flux<Customer> findByStatus(@PathVariable Boolean isActive) {
        return customerService.findByStatus(isActive);
    }

    @GetMapping("/{id}")
    public Mono<ResponseEntity<Customer>> findById(@PathVariable Long id) {
        return customerService.findById(id)
                .map(ResponseEntity::ok)
                .switchIfEmpty(ResponseEntitySupport.notFound());
    }

    @PostMapping
    public Mono<Customer> create(@Valid @RequestBody Customer customer) {
        return customerService.create(customer);
    }

    @PutMapping("/{id}")
    public Mono<Customer> update(@PathVariable Long id, @RequestBody Customer customer) {
        return customerService.update(id, customer);
    }

    @PatchMapping("/{id}/delete")
    public Mono<ResponseEntity<Customer>> logicalDelete(@PathVariable Long id) {
        return customerService.logicalDelete(id)
                .map(ResponseEntity::ok)
                .switchIfEmpty(ResponseEntitySupport.notFound());
    }

    @PatchMapping("/{id}/restore")
    public Mono<ResponseEntity<Customer>> restore(@PathVariable Long id) {
        return customerService.restore(id)
                .map(ResponseEntity::ok)
                .switchIfEmpty(ResponseEntitySupport.notFound());
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Mono<BulkImportResult> importCustomers(@RequestPart("file") FilePart file) {
        return FilePartContentReader.readBytes(file)
                .flatMap(content -> customerService.importCustomers(content, file.filename()));
    }

    @GetMapping("/export/excel")
    public Mono<ResponseEntity<Resource>> exportExcel(
            @RequestParam(name = "isActive", required = false) Boolean isActive) {
        return customerService.exportCustomersExcel(isActive)
                .map(bytes -> FileDownloadResponse.excel(bytes, buildExportFileName(isActive)));
    }

    @GetMapping("/export/pdf")
    public Mono<ResponseEntity<Resource>> exportPdf(
            @RequestParam(name = "isActive", required = false) Boolean isActive) {
        return customerService.exportCustomersPdf(isActive)
                .map(bytes -> FileDownloadResponse.pdf(bytes, buildExportFileName(isActive)));
    }

    private String buildExportFileName(Boolean isActive) {
        String status = isActive == null ? "" : isActive ? ACTIVE_SUFFIX : INACTIVE_SUFFIX;
        return CUSTOMER_FILENAME + status;
    }
}
