package com.securecommerce.platform.inventory.dto;

import com.securecommerce.platform.inventory.entity.InventoryEvent;
import com.securecommerce.platform.inventory.entity.InventoryEventType;
import com.securecommerce.platform.inventory.entity.InventoryReferenceType;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class InventoryEventResponse {
    private Long id;
    private Long productId;
    private String productName;
    private InventoryEventType eventType;
    private Integer quantityChange;
    private Integer previousStock;
    private Integer newStock;
    private String referenceId;
    private InventoryReferenceType referenceType;
    private Long actorId;
    private String actorRole;
    private String notes;
    private LocalDateTime createdAt;

    public static InventoryEventResponse from(InventoryEvent event) {
        return InventoryEventResponse.builder()
                .id(event.getId())
                .productId(event.getProduct() != null ? event.getProduct().getId() : null)
                .productName(event.getProduct() != null ? event.getProduct().getName() : "Unknown Product")
                .eventType(event.getEventType())
                .quantityChange(event.getQuantityChange())
                .previousStock(event.getPreviousStock())
                .newStock(event.getNewStock())
                .referenceId(event.getReferenceId())
                .referenceType(event.getReferenceType())
                .actorId(event.getActorId())
                .actorRole(event.getActorRole())
                .notes(event.getNotes())
                .createdAt(event.getCreatedAt())
                .build();
    }
}
