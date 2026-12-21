
package com.salesmanager.core.business.services.inventory.checkout;

import java.util.Objects;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.dao.DataIntegrityViolationException;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.repositories.inventory.checkout.CheckoutAttemptRepository;
import com.salesmanager.core.business.repositories.inventory.reservation.InventoryReservationRepository;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttemptStatus;
import com.salesmanager.core.model.inventory.reservation.InventoryReservation;
import com.salesmanager.core.model.inventory.reservation.ReservationStatus;
import com.salesmanager.core.model.merchant.MerchantStore;

@Service
public class CheckoutAttemptServiceImpl implements CheckoutAttemptService {

    private final CheckoutAttemptRepository checkoutAttemptRepository;
    private final InventoryReservationRepository inventoryReservationRepository;

    public CheckoutAttemptServiceImpl(
            CheckoutAttemptRepository checkoutAttemptRepository,
            InventoryReservationRepository inventoryReservationRepository) {
        this.checkoutAttemptRepository = checkoutAttemptRepository;
        this.inventoryReservationRepository = inventoryReservationRepository;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public CheckoutAttempt createOrGet(
            String idempotencyKey,
            Long cartId,
            Long customerId,
            MerchantStore merchantStore) throws ServiceException {

        if (idempotencyKey == null || idempotencyKey.trim().isEmpty()) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Idempotency key is required");
        }

        String normalizedKey = idempotencyKey.trim();

        if (normalizedKey.length() > 100) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Idempotency key cannot exceed 100 characters");
        }

        if (cartId == null || cartId <= 0) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Valid cart ID is required");
        }

        if (merchantStore == null || merchantStore.getId() == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Valid merchant store is required");
        }

        CheckoutAttempt existing =
                checkoutAttemptRepository
                        .findByIdempotencyKeyAndMerchantStore_Id(
                                normalizedKey,
                                merchantStore.getId());

        if (existing != null) {

            boolean sameCart = Objects.equals(
                    existing.getCartId(), cartId);

            boolean sameCustomer = Objects.equals(
                    existing.getCustomerId(), customerId);

            if (!sameCart || !sameCustomer) {
                throw new ServiceException(
                        ServiceException.EXCEPTION_VALIDATION,
                        "Idempotency key is already associated with a different checkout");
            }

            return existing;
        }

        CheckoutAttempt attempt = new CheckoutAttempt();

        attempt.setIdempotencyKey(normalizedKey);
        attempt.setCartId(cartId);
        attempt.setCustomerId(customerId);
        attempt.setMerchantStore(merchantStore);
        attempt.setStatus(CheckoutAttemptStatus.CREATED);

        try {
            return checkoutAttemptRepository.saveAndFlush(attempt);
        } catch (DataIntegrityViolationException exception) {
            // The insert transaction has already rolled back before this lookup.
            CheckoutAttempt winner = checkoutAttemptRepository
                    .findByIdempotencyKeyAndMerchantStore_Id(
                            normalizedKey,
                            merchantStore.getId());
            if (winner == null) {
                throw exception;
            }

            if (!Objects.equals(winner.getCartId(), cartId)
                    || !Objects.equals(winner.getCustomerId(), customerId)) {
                throw new ServiceException(
                        ServiceException.EXCEPTION_VALIDATION,
                        "Idempotency key is already associated with a different checkout");
            }

            return winner;
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt claimForProcessing(Long attemptId)
            throws ServiceException {
        throw new ServiceException(
                ServiceException.EXCEPTION_VALIDATION,
                "Expected physical inventory is required to process checkout");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt claimForProcessing(
            Long attemptId,
            Map<Long, Integer> expectedInventory)
            throws ServiceException {

        if (attemptId == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout attempt ID is required");
        }

        CheckoutAttempt attempt =
                checkoutAttemptRepository.findByIdForUpdate(attemptId);

        if (attempt == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout attempt not found");
        }

        if (attempt.getStatus() == CheckoutAttemptStatus.PROCESSING) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout is already being processed");
        }

        if (attempt.getStatus() != CheckoutAttemptStatus.CREATED
                && attempt.getStatus() != CheckoutAttemptStatus.RESERVED) {

            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout cannot be processed in its current state");
        }

        if (expectedInventory == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Expected inventory is required to process checkout");
        }

        List<InventoryReservation> reservations =
                inventoryReservationRepository.findByCheckoutAttemptIdForUpdate(
                        attemptId);
        Map<Long, Integer> reservedInventory = new HashMap<>();
        Date now = new Date();

        for (InventoryReservation reservation : reservations) {
            if (reservation.getStatus() != ReservationStatus.ACTIVE
                    || reservation.getExpiresAt() == null
                    || !reservation.getExpiresAt().after(now)
                    || reservation.getQuantity() == null
                    || reservation.getQuantity() <= 0
                    || reservation.getProductAvailability() == null
                    || reservation.getProductAvailability().getId() == null) {
                throw new ServiceException(
                        ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                        "Checkout inventory reservation is invalid or expired");
            }
            reservedInventory.put(
                    reservation.getProductAvailability().getId(),
                    reservation.getQuantity());
        }

        if (!expectedInventory.equals(reservedInventory)) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Checkout inventory reservations do not match physical order items");
        }

        attempt.setStatus(CheckoutAttemptStatus.PROCESSING);

        return checkoutAttemptRepository.saveAndFlush(attempt);
    }

    // ---------------------------------------------------------
    // CHECKOUT LIFECYCLE METHODS
    // ---------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt markConfirmed(Long attemptId)
            throws ServiceException {

        return transitionStatus(
                attemptId,
                CheckoutAttemptStatus.CONFIRMED,
                CheckoutAttemptStatus.PROCESSING,
                CheckoutAttemptStatus.PAYMENT_PENDING,
                CheckoutAttemptStatus.CAPTURE_PROCESSING, 
                CheckoutAttemptStatus.REQUIRES_RECONCILIATION);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt markFailed(Long attemptId)
            throws ServiceException {

        return transitionStatus(
                attemptId,
                CheckoutAttemptStatus.FAILED,
                CheckoutAttemptStatus.PROCESSING,
                CheckoutAttemptStatus.PAYMENT_PENDING,
                CheckoutAttemptStatus.REQUIRES_RECONCILIATION);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt markPaymentPending(Long attemptId)
            throws ServiceException {

        return transitionStatus(
                attemptId,
                CheckoutAttemptStatus.PAYMENT_PENDING,
                CheckoutAttemptStatus.PROCESSING);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt markRequiresReconciliation(Long attemptId)
            throws ServiceException {

        return transitionStatus(
                attemptId,
                CheckoutAttemptStatus.REQUIRES_RECONCILIATION,
                CheckoutAttemptStatus.PROCESSING,
                CheckoutAttemptStatus.PAYMENT_PENDING);
    }

    // ---------------------------------------------------------
    // COMMON STATUS TRANSITION METHOD
    // ---------------------------------------------------------

    private CheckoutAttempt transitionStatus(
            Long attemptId,
            CheckoutAttemptStatus newStatus,
            CheckoutAttemptStatus... allowedCurrentStatuses)
            throws ServiceException {

        if (attemptId == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout attempt ID is required");
        }

        CheckoutAttempt attempt =
                checkoutAttemptRepository.findByIdForUpdate(attemptId);

        if (attempt == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout attempt not found");
        }

        CheckoutAttemptStatus currentStatus = attempt.getStatus();

        // Idempotency: repeating the same transition is safe.
        if (currentStatus == newStatus) {
            return attempt;
        }

        boolean transitionAllowed = false;

        for (CheckoutAttemptStatus allowedStatus : allowedCurrentStatuses) {
            if (currentStatus == allowedStatus) {
                transitionAllowed = true;
                break;
            }
        }

        if (!transitionAllowed) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Invalid checkout status transition from "
                            + currentStatus + " to " + newStatus);
        }

        attempt.setStatus(newStatus);

        return checkoutAttemptRepository.saveAndFlush(attempt);
    }
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt linkOrder(Long attemptId, Long orderId)
            throws ServiceException {

        CheckoutAttempt attempt =
                checkoutAttemptRepository.findByIdForUpdate(attemptId);

        if (attempt == null) {
            throw new ServiceException("Checkout attempt not found");
        }

        if (orderId == null) {
            throw new ServiceException("Order ID is required");
        }

        if (attempt.getOrderId() != null
                && !attempt.getOrderId().equals(orderId)) {
            throw new ServiceException(
                    "Checkout attempt is already linked to another order");
        }

        attempt.setOrderId(orderId);

        return checkoutAttemptRepository.saveAndFlush(attempt);
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt claimForCapture(Long attemptId)
            throws ServiceException {

        CheckoutAttempt attempt =
                checkoutAttemptRepository.findByIdForUpdate(attemptId);

        if (attempt == null) {
            throw new ServiceException("Checkout attempt not found");
        }

        if (attempt.getStatus() != CheckoutAttemptStatus.PAYMENT_PENDING) {
            throw new ServiceException(
                    "Checkout is not eligible for capture. Current status: "
                            + attempt.getStatus());
        }

        attempt.setStatus(CheckoutAttemptStatus.CAPTURE_PROCESSING);

        return checkoutAttemptRepository.saveAndFlush(attempt);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CheckoutAttempt markCaptureRequiresReconciliation(Long attemptId)
            throws ServiceException {

        return transitionStatus(
                attemptId,
                CheckoutAttemptStatus.REQUIRES_RECONCILIATION,
                CheckoutAttemptStatus.CAPTURE_PROCESSING);
    }
}
