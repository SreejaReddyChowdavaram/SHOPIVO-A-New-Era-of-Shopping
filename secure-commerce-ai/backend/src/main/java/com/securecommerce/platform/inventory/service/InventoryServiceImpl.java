package com.securecommerce.platform.inventory.service;

import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.inventory.dto.BatchStockUpdateRequest;
import com.securecommerce.platform.inventory.dto.BatchStockUpdateResult;
import com.securecommerce.platform.inventory.dto.InventoryEventResponse;
import com.securecommerce.platform.inventory.entity.InventoryEvent;
import com.securecommerce.platform.inventory.entity.InventoryEventType;
import com.securecommerce.platform.inventory.entity.InventoryReferenceType;
import com.securecommerce.platform.inventory.repository.InventoryEventRepository;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.returns.entity.ReturnRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryServiceImpl implements InventoryService {

    private final ProductRepository productRepository;
    private final InventoryEventRepository inventoryEventRepository;
    private final EntityManager entityManager;

    @Override
    @Transactional
    public void reserveStockForOrder(Order order, User actor) {
        log.info("Reserving stock for order #{} ({})", order.getId(), order.getOrderReference());

        for (OrderItem item : order.getItems()) {
            if (item.getProduct() == null) continue;
            Long productId = item.getProduct().getId();

            Product product = productRepository.findByIdWithLock(productId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "Product #" + productId + " not found during stock reservation"));
            // Refresh under PESSIMISTIC_WRITE lock so Hibernate L1 cache never returns stale stockQuantity
            entityManager.refresh(product, LockModeType.PESSIMISTIC_WRITE);

            int currentStock = product.getStockQuantity();
            int requestedQty = item.getQuantity();

            if (currentStock < requestedQty) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        String.format("Insufficient stock for '%s'. Available: %d, Requested: %d",
                                product.getName(), currentStock, requestedQty));
            }

            int newStock = currentStock - requestedQty;
            product.setStockQuantity(newStock);
            productRepository.save(product);

            InventoryEvent event = InventoryEvent.builder()
                    .product(product)
                    .eventType(InventoryEventType.SALE_DEDUCTION)
                    .quantityChange(-requestedQty)
                    .previousStock(currentStock)
                    .newStock(newStock)
                    .referenceId(order.getOrderReference())
                    .referenceType(InventoryReferenceType.ORDER)
                    .actorId(actor != null ? actor.getId() : null)
                    .actorRole(actor != null && actor.getRole() != null ? actor.getRole().name() : "SYSTEM")
                    .notes("Sale deduction for Order " + order.getOrderReference())
                    .build();

            inventoryEventRepository.save(event);
            log.info("Reserved stock for product #{} ({} -> {}, change: -{})",
                    productId, currentStock, newStock, requestedQty);
        }
    }

    @Override
    @Transactional
    public void restoreStockForOrder(Order order, User actor, String reason) {
        String orderRef = order.getOrderReference();
        log.info("Checking stock restoration for order #{} ({})", order.getId(), orderRef);

        // Guard against duplicate restoration
        boolean alreadyRestored = inventoryEventRepository.existsByReferenceTypeAndReferenceIdAndEventType(
                InventoryReferenceType.ORDER, orderRef, InventoryEventType.CANCELLATION_RESTORE);

        if (alreadyRestored) {
            log.warn("Stock already restored for order {}. Skipping duplicate restoration.", orderRef);
            return;
        }

        for (OrderItem item : order.getItems()) {
            if (item.getProduct() == null) continue;
            Long productId = item.getProduct().getId();

            Product product = productRepository.findByIdWithLock(productId)
                    .orElse(null);

            if (product == null) {
                log.warn("Product #{} no longer exists. Skipping stock restoration.", productId);
                continue;
            }
            entityManager.refresh(product, LockModeType.PESSIMISTIC_WRITE);

            int currentStock = product.getStockQuantity();
            int restoreQty = item.getQuantity();
            int newStock = currentStock + restoreQty;

            product.setStockQuantity(newStock);
            productRepository.save(product);

            InventoryEvent event = InventoryEvent.builder()
                    .product(product)
                    .eventType(InventoryEventType.CANCELLATION_RESTORE)
                    .quantityChange(restoreQty)
                    .previousStock(currentStock)
                    .newStock(newStock)
                    .referenceId(orderRef)
                    .referenceType(InventoryReferenceType.ORDER)
                    .actorId(actor != null ? actor.getId() : null)
                    .actorRole(actor != null && actor.getRole() != null ? actor.getRole().name() : "SYSTEM")
                    .notes(reason != null ? reason : "Order cancellation restock for " + orderRef)
                    .build();

            inventoryEventRepository.save(event);
            log.info("Restored stock for product #{} ({} -> {}, change: +{})",
                    productId, currentStock, newStock, restoreQty);
        }
    }

    @Override
    @Transactional
    public void restoreStockForReturn(ReturnRequest returnRequest, User actor, String reason) {
        String refId = "RETURN-" + returnRequest.getId();
        log.info("Checking return stock restoration for request #{}", returnRequest.getId());

        boolean alreadyRestored = inventoryEventRepository.existsByReferenceTypeAndReferenceIdAndEventType(
                InventoryReferenceType.RETURN_REQUEST, refId, InventoryEventType.RETURN_RESTORE);

        if (alreadyRestored) {
            log.warn("Return stock already restored for {}. Skipping duplicate restoration.", refId);
            return;
        }

        OrderItem orderItem = returnRequest.getOrderItem();
        if (orderItem != null && orderItem.getProduct() != null) {
            Long productId = orderItem.getProduct().getId();
            Product product = productRepository.findByIdWithLock(productId).orElse(null);

            if (product != null) {
                int currentStock = product.getStockQuantity();
                int restoreQty = orderItem.getQuantity();
                int newStock = currentStock + restoreQty;

                product.setStockQuantity(newStock);
                productRepository.save(product);

                InventoryEvent event = InventoryEvent.builder()
                        .product(product)
                        .eventType(InventoryEventType.RETURN_RESTORE)
                        .quantityChange(restoreQty)
                        .previousStock(currentStock)
                        .newStock(newStock)
                        .referenceId(refId)
                        .referenceType(InventoryReferenceType.RETURN_REQUEST)
                        .actorId(actor != null ? actor.getId() : null)
                        .actorRole(actor != null && actor.getRole() != null ? actor.getRole().name() : "SYSTEM")
                        .notes(reason != null ? reason : "Approved return restock for return #" + returnRequest.getId())
                        .build();

                inventoryEventRepository.save(event);
                log.info("Restored stock for return #{}, product #{} ({} -> {})",
                        returnRequest.getId(), productId, currentStock, newStock);
            }
        }
    }

    @Override
    @Transactional
    public InventoryEventResponse adjustStockManually(Long productId, int newQuantity, User actor, String reason) {
        Product product = productRepository.findByIdWithLock(productId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found: " + productId));

        validateUserCanModifyProduct(actor, product);

        int currentStock = product.getStockQuantity();
        int delta = newQuantity - currentStock;

        product.setStockQuantity(newQuantity);
        productRepository.save(product);

        InventoryEvent event = InventoryEvent.builder()
                .product(product)
                .eventType(InventoryEventType.MANUAL_ADJUSTMENT)
                .quantityChange(delta)
                .previousStock(currentStock)
                .newStock(newQuantity)
                .referenceId("MANUAL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .referenceType(InventoryReferenceType.MANUAL)
                .actorId(actor != null ? actor.getId() : null)
                .actorRole(actor != null && actor.getRole() != null ? actor.getRole().name() : "UNKNOWN")
                .notes(reason != null ? reason : "Manual stock adjustment")
                .build();

        InventoryEvent saved = inventoryEventRepository.save(event);
        log.info("Manual stock adjustment for product #{}: {} -> {} (delta: {}) by user #{}",
                productId, currentStock, newQuantity, delta, actor != null ? actor.getId() : null);

        return InventoryEventResponse.from(saved);
    }

    @Override
    @Transactional
    public BatchStockUpdateResult batchUpdateStock(BatchStockUpdateRequest request, User actor) {
        String batchRef = "BATCH-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        List<BatchStockUpdateResult.BatchItemResult> results = new ArrayList<>();
        int updatedCount = 0;

        for (BatchStockUpdateRequest.BatchStockItem item : request.getItems()) {
            try {
                Product product = productRepository.findByIdWithLock(item.getProductId())
                        .orElseThrow(() -> new IllegalArgumentException("Product not found: " + item.getProductId()));

                validateUserCanModifyProduct(actor, product);

                int previousStock = product.getStockQuantity();
                int newStock = item.getNewQuantity();
                int delta = newStock - previousStock;

                product.setStockQuantity(newStock);
                productRepository.save(product);

                InventoryEvent event = InventoryEvent.builder()
                        .product(product)
                        .eventType(InventoryEventType.BATCH_UPDATE)
                        .quantityChange(delta)
                        .previousStock(previousStock)
                        .newStock(newStock)
                        .referenceId(batchRef)
                        .referenceType(InventoryReferenceType.BATCH)
                        .actorId(actor != null ? actor.getId() : null)
                        .actorRole(actor != null && actor.getRole() != null ? actor.getRole().name() : "UNKNOWN")
                        .notes(item.getReason() != null ? item.getReason() : "Batch inventory update " + batchRef)
                        .build();

                inventoryEventRepository.save(event);

                results.add(BatchStockUpdateResult.BatchItemResult.builder()
                        .productId(product.getId())
                        .productName(product.getName())
                        .previousStock(previousStock)
                        .newStock(newStock)
                        .success(true)
                        .message("Stock updated from " + previousStock + " to " + newStock)
                        .build());
                updatedCount++;
            } catch (Exception ex) {
                log.warn("Batch stock update item failed for product #{}: {}", item.getProductId(), ex.getMessage());
                results.add(BatchStockUpdateResult.BatchItemResult.builder()
                        .productId(item.getProductId())
                        .success(false)
                        .message(ex.getMessage())
                        .build());
            }
        }

        return BatchStockUpdateResult.builder()
                .totalRequested(request.getItems().size())
                .updatedCount(updatedCount)
                .results(results)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InventoryEventResponse> getProductEvents(Long productId, Pageable pageable) {
        return inventoryEventRepository.findByProductIdOrderByCreatedAtDesc(productId, pageable)
                .map(InventoryEventResponse::from);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InventoryEventResponse> getSellerEvents(Long sellerId, Pageable pageable) {
        return inventoryEventRepository.findBySellerId(sellerId, pageable)
                .map(InventoryEventResponse::from);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InventoryEventResponse> getAllEvents(Pageable pageable) {
        return inventoryEventRepository.findAllEventsWithProduct(pageable)
                .map(InventoryEventResponse::from);
    }

    private void validateUserCanModifyProduct(User actor, Product product) {
        if (actor == null) return;
        if (actor.getRole() == User.Role.ADMIN) return; // Admin can modify any product
        if (actor.getRole() == User.Role.SELLER) {
            if (product.getSeller() == null || !product.getSeller().getId().equals(actor.getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "You do not have permission to modify inventory for this product");
            }
            return;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only sellers and admins can adjust inventory");
    }
}
