package com.salesmanager.core.business.services.inventory.reservation;

import java.util.List;
import java.util.Map;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.reservation.InventoryReservation;

public interface ReservationService {

    InventoryReservation reserve(
            CheckoutAttempt checkoutAttempt,
            Long availabilityId,
            Integer quantity
    ) throws ServiceException;

    InventoryReservation confirm(Long reservationId) throws ServiceException;

    InventoryReservation release(Long reservationId) throws ServiceException;

    int expireReservations() throws ServiceException;

    List<InventoryReservation> reserveAll(
            CheckoutAttempt checkoutAttempt,
            Map<Long, Integer> requestedItems
    ) throws ServiceException;

    void confirmAll(List<InventoryReservation> reservations)
            throws ServiceException;

    void releaseAll(List<InventoryReservation> reservations)
            throws ServiceException;
}