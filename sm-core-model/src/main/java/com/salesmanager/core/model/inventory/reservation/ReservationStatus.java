package com.salesmanager.core.model.inventory.reservation;

/**
 * Represents the lifecycle state of an inventory reservation.
 */
public enum ReservationStatus {

    /**
     * Inventory is temporarily reserved while checkout/payment is pending.
     */
    ACTIVE,

    /**
     * Payment/order completion succeeded and inventory was deducted.
     */
    CONFIRMED,

    /**
     * Reservation was explicitly released.
     */
    RELEASED,

    /**
     * Reservation expired and its reserved quantity was released.
     */
    EXPIRED
}