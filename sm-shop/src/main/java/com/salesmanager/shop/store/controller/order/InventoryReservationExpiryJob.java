package com.salesmanager.shop.store.controller.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.salesmanager.core.business.services.inventory.reservation.ReservationService;

@Component
public class InventoryReservationExpiryJob {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(InventoryReservationExpiryJob.class);

    private final ReservationService reservationService;

    public InventoryReservationExpiryJob(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @Scheduled(fixedDelayString = "${shopizer.inventory.reservation.expiry-delay-ms:60000}")
    public void expireReservations() {
        try {
            reservationService.expireReservations();
        } catch (Exception e) {
            LOGGER.error("Failed to expire inventory reservations", e);
        }
    }
}
