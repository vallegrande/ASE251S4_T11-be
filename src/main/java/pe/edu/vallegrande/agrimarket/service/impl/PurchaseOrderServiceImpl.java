package pe.edu.vallegrande.agrimarket.service.impl;

import pe.edu.vallegrande.agrimarket.service.EnumValueParser;
import pe.edu.vallegrande.agrimarket.service.InventoryService;
import pe.edu.vallegrande.agrimarket.service.OrderReferenceValidator;
import pe.edu.vallegrande.agrimarket.service.PurchaseOrderService;
import pe.edu.vallegrande.agrimarket.dto.CreatePurchaseOrderRequest;
import pe.edu.vallegrande.agrimarket.dto.PurchaseOrderItemDTO;
import pe.edu.vallegrande.agrimarket.dto.PurchaseOrderWithDetailsDTO;
import pe.edu.vallegrande.agrimarket.dto.StatusUpdateRequest;
import pe.edu.vallegrande.agrimarket.dto.UpdatePurchaseOrderRequest;
import pe.edu.vallegrande.agrimarket.exception.ResourceNotFoundException;
import pe.edu.vallegrande.agrimarket.model.sql.PurchaseOrder;
import pe.edu.vallegrande.agrimarket.model.sql.PurchaseOrderDetail;
import pe.edu.vallegrande.agrimarket.model.sql.PurchaseOrderStatus;
import pe.edu.vallegrande.agrimarket.repository.mongo.SupplierRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PurchaseOrderDetailRepository;
import pe.edu.vallegrande.agrimarket.repository.sql.PurchaseOrderRepository;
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
public class PurchaseOrderServiceImpl implements PurchaseOrderService {

    private static final String STATUS_VALUES_MESSAGE_PREFIX = "status debe ser uno de: ";
    private static final String INITIAL_STATUS_MESSAGE = "Una orden nueva debe iniciar con status PENDING";
    private static final String EDITABLE_STATUS_MESSAGE = "Solo se puede editar una orden de compra PENDING";
    private static final String UPDATE_STATUS_ENDPOINT_MESSAGE =
            "Usa PATCH /api/purchase-orders/{id}/status para cambiar el estado";
    private static final String REQUIRED_STORE_MESSAGE =
            "La orden necesita storeId para recibir el inventario";
    private static final String EMPTY_ITEMS_MESSAGE = "Debe registrar al menos un item en la purchase order";

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderDetailRepository purchaseOrderDetailRepository;
    private final SupplierRepository supplierRepository;
    private final OrderReferenceValidator orderReferenceValidator;
    private final InventoryService inventoryService;
    private final TransactionalOperator transactionalOperator;

    @Override
    public Flux<PurchaseOrderWithDetailsDTO> findAllWithDetails() {
        return purchaseOrderRepository.findAll()
                .flatMap(this::findWithDetails);
    }

    @Override
    public Mono<PurchaseOrderWithDetailsDTO> findByIdWithDetails(Integer id) {
        return purchaseOrderRepository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("PurchaseOrder no encontrado con id: " + id)))
                .flatMap(this::findWithDetails);
    }

    private Mono<PurchaseOrderWithDetailsDTO> findWithDetails(PurchaseOrder purchaseOrder) {
        return purchaseOrderDetailRepository.findByPurchaseOrderId(purchaseOrder.getPurchaseOrderId())
                .collectList()
                .map(details -> buildDTO(purchaseOrder, details));
    }

    @Override
    public Mono<PurchaseOrderWithDetailsDTO> create(CreatePurchaseOrderRequest req) {
        return createPurchaseOrder(req).as(transactionalOperator::transactional);
    }

    @Override
    public Mono<List<PurchaseOrderWithDetailsDTO>> createBatch(List<CreatePurchaseOrderRequest> requests) {
        return Flux.fromIterable(requests)
                .concatMap(this::createPurchaseOrder)
                .collectList()
                .as(transactionalOperator::transactional);
    }

    private Mono<PurchaseOrderWithDetailsDTO> createPurchaseOrder(CreatePurchaseOrderRequest req) {
        return validateInitialStatus(req.getStatus())
                .then(validateCreate(req))
                .then(Mono.defer(() -> persistNewPurchaseOrder(req)));
    }

    private Mono<PurchaseOrderWithDetailsDTO> persistNewPurchaseOrder(CreatePurchaseOrderRequest request) {
        PurchaseOrder purchaseOrder = buildPurchaseOrder(request, LocalDateTime.now());
        return purchaseOrderRepository.save(purchaseOrder)
                .flatMap(savedOrder -> saveOrderDetails(savedOrder, request.getItems()));
    }

    private PurchaseOrder buildPurchaseOrder(CreatePurchaseOrderRequest request, LocalDateTime createdAt) {
        return PurchaseOrder.builder()
                .purchaseOrderDate(request.getPurchaseOrderDate())
                .status(PurchaseOrderStatus.PENDING.name())
                .totalAmount(calculateTotal(request.getItems()))
                .supplierId(request.getSupplierId())
                .storeId(request.getStoreId())
                .notes(request.getNotes())
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .build();
    }

    @Override
    public Mono<PurchaseOrderWithDetailsDTO> update(Integer id, UpdatePurchaseOrderRequest req) {
        return purchaseOrderRepository.findById(id)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("PurchaseOrder no encontrado con id: " + id)))
                .flatMap(existingPo -> validateEditable(existingPo)
                        .then(validateUpdateStatus(req.getStatus()))
                        .then(validateUpdate(req))
                        .then(Mono.defer(() -> updatePurchaseOrder(id, existingPo, req)))
                );
    }

    private Mono<PurchaseOrderWithDetailsDTO> updatePurchaseOrder(
            Integer id, PurchaseOrder existingPo, UpdatePurchaseOrderRequest req) {
        existingPo.setPurchaseOrderDate(req.getPurchaseOrderDate());
        existingPo.setTotalAmount(calculateTotal(req.getItems()));
        existingPo.setSupplierId(req.getSupplierId());
        existingPo.setStoreId(req.getStoreId());
        existingPo.setNotes(req.getNotes());
        existingPo.setUpdatedAt(LocalDateTime.now());

        return purchaseOrderRepository.save(existingPo)
                .flatMap(updatedPo -> purchaseOrderDetailRepository.deleteByPurchaseOrderId(id)
                        .then(saveOrderDetails(updatedPo, req.getItems())))
                .as(transactionalOperator::transactional);
    }

    private Mono<PurchaseOrderWithDetailsDTO> saveOrderDetails(
            PurchaseOrder purchaseOrder, List<PurchaseOrderItemDTO> items) {
        return Flux.fromIterable(items)
                .map(item -> toDetail(item, purchaseOrder.getPurchaseOrderId()))
                .flatMap(purchaseOrderDetailRepository::save)
                .collectList()
                .map(details -> buildDTO(purchaseOrder, details));
    }

    @Override
    public Mono<PurchaseOrderWithDetailsDTO> updateStatus(Integer id, StatusUpdateRequest req) {
        return parseNextStatus(req.status())
                .flatMap(nextStatus -> findPurchaseOrderForStatusUpdate(id)
                        .flatMap(order -> transitionPurchaseOrderStatus(id, order, nextStatus))
                        .as(transactionalOperator::transactional));
    }

    private Mono<PurchaseOrderStatus> parseNextStatus(String status) {
        return Mono.fromCallable(() -> EnumValueParser.parse(
                status, PurchaseOrderStatus.class, STATUS_VALUES_MESSAGE_PREFIX + List.of(PurchaseOrderStatus.values())));
    }

    private Mono<PurchaseOrder> findPurchaseOrderForStatusUpdate(Integer id) {
        return purchaseOrderRepository.findById(id)
                .switchIfEmpty(Mono.error(
                        new ResourceNotFoundException("PurchaseOrder no encontrado con id: " + id)));
    }

    private Mono<PurchaseOrderWithDetailsDTO> transitionPurchaseOrderStatus(
            Integer id, PurchaseOrder order, PurchaseOrderStatus nextStatus) {
        if (nextStatus.name().equals(order.getStatus())) {
            return findByIdWithDetails(id);
        }
        return validateStatusTransition(order)
                .then(receiveStockIfNeeded(id, order, nextStatus))
                .then(saveUpdatedStatus(id, order, nextStatus));
    }

    private Mono<Void> validateStatusTransition(PurchaseOrder order) {
        if (!PurchaseOrderStatus.PENDING.name().equalsIgnoreCase(order.getStatus())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Solo una orden PENDING puede cambiar a RECEIVED o CANCELLED"));
        }
        return Mono.empty();
    }

    private Mono<Void> receiveStockIfNeeded(
            Integer id, PurchaseOrder order, PurchaseOrderStatus nextStatus) {
        if (nextStatus != PurchaseOrderStatus.RECEIVED) {
            return Mono.empty();
        }
        if (order.getStoreId() == null) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, REQUIRED_STORE_MESSAGE));
        }
        return purchaseOrderDetailRepository.findByPurchaseOrderId(id)
                .concatMap(item -> inventoryService.increaseStock(
                        item.getProductId(), order.getStoreId(), item.getQuantity()))
                .then();
    }

    private Mono<PurchaseOrderWithDetailsDTO> saveUpdatedStatus(
            Integer id, PurchaseOrder order, PurchaseOrderStatus nextStatus) {
        order.setStatus(nextStatus.name());
        order.setUpdatedAt(LocalDateTime.now());
        return purchaseOrderRepository.save(order)
                .flatMap(this::findWithDetails);
    }

    private Mono<Void> validateInitialStatus(String status) {
        return Mono.fromCallable(() -> EnumValueParser.parse(
                        status, PurchaseOrderStatus.class, INITIAL_STATUS_MESSAGE))
                .flatMap(initialStatus -> initialStatus == PurchaseOrderStatus.PENDING
                        ? Mono.empty()
                        : Mono.error(new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                INITIAL_STATUS_MESSAGE)));
    }

    private Mono<Void> validateEditable(PurchaseOrder order) {
        if (!PurchaseOrderStatus.PENDING.name().equalsIgnoreCase(order.getStatus())) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    EDITABLE_STATUS_MESSAGE));
        }
        return Mono.empty();
    }

    private Mono<Void> validateUpdateStatus(String status) {
        return Mono.fromCallable(() -> EnumValueParser.parse(
                        status, PurchaseOrderStatus.class,
                        UPDATE_STATUS_ENDPOINT_MESSAGE))
                .flatMap(requestedStatus -> requestedStatus == PurchaseOrderStatus.PENDING
                        ? Mono.empty()
                        : Mono.error(new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                UPDATE_STATUS_ENDPOINT_MESSAGE)));
    }

    private BigDecimal calculateTotal(List<PurchaseOrderItemDTO> items) {
        return items.stream()
                .map(item -> item.unitPrice().multiply(BigDecimal.valueOf(item.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Mono<Void> validateCreate(CreatePurchaseOrderRequest req) {
        return validateReferences(req.getStoreId(), req.getSupplierId(), req.getItems());
    }

    private Mono<Void> validateUpdate(UpdatePurchaseOrderRequest req) {
        return validateReferences(req.getStoreId(), req.getSupplierId(), req.getItems());
    }

    private Mono<Void> validateReferences(
            Integer storeId, String supplierId, List<PurchaseOrderItemDTO> items) {
        return orderReferenceValidator.validateStoreAndProducts(
                        storeId,
                        items == null ? null : items.stream().map(PurchaseOrderItemDTO::productId).toList(),
                        EMPTY_ITEMS_MESSAGE)
                .then(validateSupplierExists(supplierId));
    }

    private Mono<Void> validateSupplierExists(String supplierId) {
        return orderReferenceValidator.validateNumericReferenceExists(
                supplierId, "supplierId", supplierRepository::existsById, "Supplier no existe con id: ");
    }

    private PurchaseOrderDetail toDetail(PurchaseOrderItemDTO item, Integer purchaseOrderId) {
        return PurchaseOrderDetail.builder()
                .quantity(item.quantity())
                .unitPrice(item.unitPrice())
                .productId(item.productId())
                .purchaseOrderId(purchaseOrderId)
                .build();
    }

    private PurchaseOrderWithDetailsDTO buildDTO(PurchaseOrder po, java.util.List<PurchaseOrderDetail> items) {
        return PurchaseOrderWithDetailsDTO.builder()
                .purchaseOrderId(po.getPurchaseOrderId())
                .purchaseOrderDate(po.getPurchaseOrderDate())
                .status(po.getStatus())
                .totalAmount(po.getTotalAmount())
                .supplierId(po.getSupplierId())
                .storeId(po.getStoreId())
                .notes(po.getNotes())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .items(items)
                .build();
    }
}
