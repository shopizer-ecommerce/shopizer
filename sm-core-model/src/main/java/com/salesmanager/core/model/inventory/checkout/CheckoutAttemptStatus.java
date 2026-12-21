package com.salesmanager.core.model.inventory.checkout;

public enum CheckoutAttemptStatus {

    CREATED,
    RESERVED,
    PROCESSING,
    PAYMENT_PENDING,
    CAPTURE_PROCESSING,
    CONFIRMED,
    FAILED,
    EXPIRED,
    REQUIRES_RECONCILIATION
}