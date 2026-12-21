
package com.salesmanager.core.business.repositories.inventory.reservation;

import java.util.Date;
import java.util.List;

import javax.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.salesmanager.core.model.inventory.reservation.InventoryReservation;
import com.salesmanager.core.model.inventory.reservation.ReservationStatus;

public interface InventoryReservationRepository
        extends JpaRepository<InventoryReservation, Long> {

    /**
     * Locks a reservation record for exclusive modification.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM InventoryReservation r WHERE r.id = :reservationId")
    InventoryReservation findByIdForUpdate(
            @Param("reservationId") Long reservationId);

    /**
     * Finds a reservation for a particular checkout and inventory record.
     */
    InventoryReservation findByCheckoutAttempt_IdAndProductAvailability_Id(
            Long checkoutAttemptId,
            Long availabilityId);

    /**
     * Retrieves all reservations associated with a checkout.
     */
    List<InventoryReservation> findByCheckoutAttempt_Id(Long checkoutAttemptId);
    
    List<InventoryReservation> findByProductAvailability_Id(Long availabilityId);
    
    /**
     * Calculates the quantity protected by active, unexpired reservations.
     */
    @Query("SELECT COALESCE(SUM(r.quantity), 0) "
            + "FROM InventoryReservation r "
            + "WHERE r.productAvailability.id = :availabilityId "
            + "AND r.status = :status "
            + "AND r.expiresAt > :currentTime")
    Long sumActiveReservedQuantity(
            @Param("availabilityId") Long availabilityId,
            @Param("status") ReservationStatus status,
            @Param("currentTime") Date currentTime);

    /**
     * Finds reservations eligible for expiration.
     */
    List<InventoryReservation> findByStatusAndExpiresAtLessThanEqual(
            ReservationStatus status,
            Date currentTime);
}
