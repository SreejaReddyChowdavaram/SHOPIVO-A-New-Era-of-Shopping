package com.securecommerce.platform.inventory.service;

import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.inventory.dto.BatchStockUpdateRequest;
import com.securecommerce.platform.inventory.dto.BatchStockUpdateResult;
import com.securecommerce.platform.inventory.dto.InventoryEventResponse;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.returns.entity.ReturnRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface InventoryService {

    /**
     * Concurrency-safe stock deduction during order placement using pessimistic write locks.
     */
    void reserveStockForOrder(Order order, User actor);

    /**
     * Exactly-once concurrency-safe stock restoration for cancelled orders.
     * Guaranteed to never double-restore stock across repeated calls or retries.
     */
    void restoreStockForOrder(Order order, User actor, String reason);

    /**
     * Exactly-once stock restoration for approved return requests.
     */
    void restoreStockForReturn(ReturnRequest returnRequest, User actor, String reason);

    /**
     * Single product manual stock adjustment by seller or admin.
     */
    InventoryEventResponse adjustStockManually(Long productId, int newQuantity, User actor, String reason);

    /**
     * Atomic/concurrency-safe batch stock updates for a seller's products.
     */
    BatchStockUpdateResult batchUpdateStock(BatchStockUpdateRequest request, User actor);

    /**
     * Paginated stock movement audit trail for a single product.
     */
    Page<InventoryEventResponse> getProductEvents(Long productId, Pageable pageable);

    /**
     * Paginated stock movement audit trail for all products belonging to a seller.
     */
    Page<InventoryEventResponse> getSellerEvents(Long sellerId, Pageable pageable);

    /**
     * Platform-wide paginated stock movement audit trail for administrators.
     */
    Page<InventoryEventResponse> getAllEvents(Pageable pageable);
}
