package com.securecommerce.platform.inventory.repository;

import com.securecommerce.platform.inventory.entity.InventoryEvent;
import com.securecommerce.platform.inventory.entity.InventoryEventType;
import com.securecommerce.platform.inventory.entity.InventoryReferenceType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface InventoryEventRepository extends JpaRepository<InventoryEvent, Long> {

    Page<InventoryEvent> findByProductIdOrderByCreatedAtDesc(Long productId, Pageable pageable);

    @Query("SELECT e FROM InventoryEvent e JOIN FETCH e.product p WHERE p.seller.id = :sellerId ORDER BY e.createdAt DESC")
    Page<InventoryEvent> findBySellerId(@Param("sellerId") Long sellerId, Pageable pageable);

    @Query(value = "SELECT e FROM InventoryEvent e JOIN FETCH e.product ORDER BY e.createdAt DESC",
           countQuery = "SELECT COUNT(e) FROM InventoryEvent e")
    Page<InventoryEvent> findAllEventsWithProduct(Pageable pageable);

    boolean existsByReferenceTypeAndReferenceIdAndEventTypeAndProductId(
            InventoryReferenceType referenceType,
            String referenceId,
            InventoryEventType eventType,
            Long productId
    );

    boolean existsByReferenceTypeAndReferenceIdAndEventType(
            InventoryReferenceType referenceType,
            String referenceId,
            InventoryEventType eventType
    );

    List<InventoryEvent> findTop10ByProductIdOrderByCreatedAtDesc(Long productId);
}
