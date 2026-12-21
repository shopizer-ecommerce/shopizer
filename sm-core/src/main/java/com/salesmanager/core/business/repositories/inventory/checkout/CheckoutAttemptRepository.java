package com.salesmanager.core.business.repositories.inventory.checkout;


import javax.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;

public interface CheckoutAttemptRepository
        extends JpaRepository<CheckoutAttempt, Long> {

    /**
     * Finds a checkout attempt using its idempotency key
     * within a particular merchant store.
     */
    @Transactional(readOnly = true)
    CheckoutAttempt findByIdempotencyKeyAndMerchantStore_Id(
            String idempotencyKey,
            Integer  merchantStoreId);

    /**
     * Locks an existing checkout attempt for exclusive modification.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CheckoutAttempt c WHERE c.id = :attemptId")
    CheckoutAttempt findByIdForUpdate(
            @Param("attemptId") Long attemptId);
    CheckoutAttempt findByOrderId(Long orderId);

}
