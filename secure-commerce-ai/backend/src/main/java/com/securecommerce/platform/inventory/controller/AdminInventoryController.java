package com.securecommerce.platform.inventory.controller;

import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.common.ApiResponse;
import com.securecommerce.platform.inventory.dto.InventoryEventResponse;
import com.securecommerce.platform.inventory.dto.ManualStockAdjustRequest;
import com.securecommerce.platform.inventory.service.InventoryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/inventory")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminInventoryController {

    private final InventoryService inventoryService;

    @PatchMapping("/{productId}")
    public ResponseEntity<ApiResponse<InventoryEventResponse>> adjustStock(
            @PathVariable Long productId,
            @Valid @RequestBody ManualStockAdjustRequest request,
            @AuthenticationPrincipal User currentUser) {
        InventoryEventResponse result = inventoryService.adjustStockManually(
                productId, request.getNewQuantity(), currentUser, request.getReason());
        return ResponseEntity.ok(ApiResponse.success("Stock updated successfully by admin", result));
    }

    @GetMapping("/history")
    public ResponseEntity<ApiResponse<Page<InventoryEventResponse>>> getAllInventoryHistory(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<InventoryEventResponse> page = inventoryService.getAllEvents(pageable);
        return ResponseEntity.ok(ApiResponse.success("Platform inventory audit history retrieved", page));
    }

    @GetMapping("/{productId}/history")
    public ResponseEntity<ApiResponse<Page<InventoryEventResponse>>> getProductInventoryHistory(
            @PathVariable Long productId,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<InventoryEventResponse> page = inventoryService.getProductEvents(productId, pageable);
        return ResponseEntity.ok(ApiResponse.success("Product inventory history retrieved", page));
    }
}
