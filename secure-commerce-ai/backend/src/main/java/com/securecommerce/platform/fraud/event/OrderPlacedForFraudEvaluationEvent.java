package com.securecommerce.platform.fraud.event;

/**
 * Domain event published when an order is placed.
 * Carries only primitive identifiers to guarantee no open or invalid JPA persistence context
 * is leaked across threads.
 */
public record OrderPlacedForFraudEvaluationEvent(Long orderId, Long customerId) {
}
