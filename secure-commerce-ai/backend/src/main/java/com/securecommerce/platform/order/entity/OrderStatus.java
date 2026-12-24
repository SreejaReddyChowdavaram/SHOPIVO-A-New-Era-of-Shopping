package com.securecommerce.platform.order.entity;

import com.securecommerce.platform.user.entity.User;

import java.util.List;
import java.util.Map;

public enum OrderStatus {
    PENDING,
    CONFIRMED,
    PROCESSING,
    SHIPPED,
    DELIVERED,
    CANCELLED,
    CANCELLATION_REQUESTED;

    private static final Map<OrderStatus, List<OrderStatus>> FORWARD_TRANSITIONS = Map.of(
            PENDING, List.of(CONFIRMED, CANCELLED, CANCELLATION_REQUESTED),
            CONFIRMED, List.of(PROCESSING, CANCELLED, CANCELLATION_REQUESTED),
            PROCESSING, List.of(SHIPPED, CANCELLED),
            SHIPPED, List.of(DELIVERED, CANCELLED),
            DELIVERED, List.of(),
            CANCELLED, List.of(),
            CANCELLATION_REQUESTED, List.of(CANCELLED, CONFIRMED)
    );

    /**
     * Determines if a transition from current status to next status is permitted for the given role.
     * Admin can cancel or advance any status forward.
     * Seller can advance forward (CONFIRMED -> PROCESSING -> SHIPPED).
     * When CANCELLATION_REQUESTED, seller can approve (transition to CANCELLED) or reject (transition back to CONFIRMED).
     */
    public boolean canTransitionTo(OrderStatus next, User.Role role) {
        if (this == next) return true;
        if (this == DELIVERED || this == CANCELLED) return false; // terminal states

        if (role == User.Role.ADMIN) {
            return FORWARD_TRANSITIONS.getOrDefault(this, List.of()).contains(next);
        }

        if (role == User.Role.SELLER) {
            if (this == CANCELLATION_REQUESTED && (next == CANCELLED || next == CONFIRMED)) {
                return true;
            }
            if (next == CANCELLED) return false; // Sellers cannot unilaterally cancel the entire multi-item order
            return FORWARD_TRANSITIONS.getOrDefault(this, List.of()).contains(next);
        }

        return false;
    }
}
