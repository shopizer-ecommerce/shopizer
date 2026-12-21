package com.salesmanager.core.business.services.inventory.reservation;


import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttemptStatus;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import com.salesmanager.core.model.merchant.MerchantStore;
import java.util.Date;
import java.util.List;
import java.util.EnumSet;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.repositories.catalog.product.availability.ProductAvailabilityRepository;
import com.salesmanager.core.business.repositories.inventory.reservation.InventoryReservationRepository;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.inventory.reservation.InventoryReservation;
import com.salesmanager.core.model.inventory.reservation.ReservationStatus;
import com.salesmanager.core.business.repositories.inventory.checkout.CheckoutAttemptRepository;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttemptStatus;
@Service
public class ReservationServiceImpl implements ReservationService {

    private static final Set<CheckoutAttemptStatus> PAYMENT_PROTECTED_STATUSES =
            EnumSet.of(
                    CheckoutAttemptStatus.PROCESSING,
                    CheckoutAttemptStatus.PAYMENT_PENDING,
                    CheckoutAttemptStatus.CAPTURE_PROCESSING,
                    CheckoutAttemptStatus.REQUIRES_RECONCILIATION);

    private final ProductAvailabilityRepository productAvailabilityRepository;

    private final InventoryReservationRepository inventoryReservationRepository;
    
    private final CheckoutAttemptRepository checkoutAttemptRepository;
    
    public ReservationServiceImpl(
            ProductAvailabilityRepository productAvailabilityRepository,
            InventoryReservationRepository inventoryReservationRepository,
            CheckoutAttemptRepository checkoutAttemptRepository) {

        this.productAvailabilityRepository = productAvailabilityRepository;
        this.inventoryReservationRepository = inventoryReservationRepository;
        this.checkoutAttemptRepository = checkoutAttemptRepository;
    }
    /**
     * Reserves inventory for all physical items in a checkout.
     *
     * All reservations are created within one database transaction.
     * If any reservation fails, the entire operation is rolled back.
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<InventoryReservation> reserveAll(
            CheckoutAttempt checkoutAttempt,
            Map<Long, Integer> requestedItems) throws ServiceException {

        // 1. Validate input
        if (checkoutAttempt == null
                || checkoutAttempt.getId() == null
                || requestedItems == null
                || requestedItems.isEmpty()) {

            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Invalid bulk inventory reservation request");
        }

        // 2. Validate entries before sorting
        for (Map.Entry<Long, Integer> entry : requestedItems.entrySet()) {

            if (entry.getKey() == null
                    || entry.getValue() == null
                    || entry.getValue() <= 0) {

                throw new ServiceException(
                        ServiceException.EXCEPTION_VALIDATION,
                        "Invalid inventory item in bulk reservation request");
            }
        }

        // 3. Sort inventory IDs to maintain consistent lock ordering
        Map<Long, Integer> sortedItems = new TreeMap<>(requestedItems);

        // 4. Store successfully created reservations
        List<InventoryReservation> reservations = new ArrayList<>();

        // 5. Reserve each inventory item
        for (Map.Entry<Long, Integer> entry : sortedItems.entrySet()) {

            InventoryReservation reservation =
                    reserve(checkoutAttempt, entry.getKey(), entry.getValue());

            reservations.add(reservation);
        }

        return reservations;
    }
    /**
     * Reserves inventory for a checkout.
     *
     * Physical stock is not reduced at this stage.
     * Instead, an ACTIVE reservation is created.
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public InventoryReservation reserve(
            CheckoutAttempt checkoutAttempt,
            Long availabilityId,
            Integer quantity) throws ServiceException {

        // 1. Validate input
        if (checkoutAttempt == null
                || checkoutAttempt.getId() == null
                || availabilityId == null
                || quantity == null
                || quantity <= 0) {

            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Invalid inventory reservation request");
        }

        // 2. Lock checkout attempt
        CheckoutAttempt lockedAttempt =
                checkoutAttemptRepository.findByIdForUpdate(
                        checkoutAttempt.getId());

        if (lockedAttempt == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout attempt not found");
        }

        // 3. Only CREATED or RESERVED attempts can reserve inventory
        CheckoutAttemptStatus attemptStatus = lockedAttempt.getStatus();

        if (attemptStatus != CheckoutAttemptStatus.CREATED
                && attemptStatus != CheckoutAttemptStatus.RESERVED) {

            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout attempt is not eligible for inventory reservation");
        }

        // 4. Lock inventory record
        ProductAvailability availability =
                productAvailabilityRepository.findByIdForUpdate(availabilityId);

        if (availability == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Inventory record not found");
        }
     // Validate merchant ownership
        MerchantStore checkoutMerchant = lockedAttempt.getMerchantStore();
        MerchantStore inventoryMerchant = availability.getMerchantStore();

        if (checkoutMerchant == null || checkoutMerchant.getId() == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Checkout merchant is invalid");
        }

        // Product must belong to the checkout merchant.
        if (availability.getProduct() == null
                || availability.getProduct().getMerchantStore() == null
                || !checkoutMerchant.getId().equals(
                        availability.getProduct().getMerchantStore().getId())) {

            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Product does not belong to the checkout merchant");
        }

        // If availability has its own merchant, it must match too.
        if (inventoryMerchant != null
                && !checkoutMerchant.getId().equals(inventoryMerchant.getId())) {

            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Inventory record belongs to another merchant");
        }

        // 5. Check for an existing reservation
        InventoryReservation existing =
                inventoryReservationRepository
                        .findByCheckoutAttempt_IdAndProductAvailability_Id(
                                lockedAttempt.getId(),
                                availabilityId);

        if (existing != null) {

            Date currentTime = new Date();

            boolean active =
                    existing.getStatus() == ReservationStatus.ACTIVE;

            boolean notExpired =
                    existing.getExpiresAt() != null
                    && existing.getExpiresAt().after(currentTime);

            if (active && notExpired) {

                Integer existingQuantity = existing.getQuantity();

                if (existingQuantity == null
                        || !existingQuantity.equals(quantity)) {

                    throw new ServiceException(
                            ServiceException.EXCEPTION_VALIDATION,
                            "Existing reservation quantity does not match "
                                    + "the requested quantity");
                }

                return existing;
            }

            boolean expiredReusable = existing.getStatus() == ReservationStatus.EXPIRED
                    || (existing.getStatus() == ReservationStatus.ACTIVE
                            && existing.getExpiresAt() != null
                            && !existing.getExpiresAt().after(currentTime));

            if (!expiredReusable
                    || (lockedAttempt.getStatus() != CheckoutAttemptStatus.CREATED
                    && lockedAttempt.getStatus() != CheckoutAttemptStatus.RESERVED)) {
                throw new ServiceException(
                        ServiceException.EXCEPTION_VALIDATION,
                        "This checkout reservation is no longer reusable");
            }
        }

        // 6. Read physical stock
        Integer stock = availability.getProductQuantity();

        int physicalStock = stock == null ? 0 : stock;

        // 7. Calculate active reserved quantity
        Date now = new Date();

        Long reservedQuantity =
                inventoryReservationRepository.sumActiveReservedQuantity(
                        availabilityId,
                        ReservationStatus.ACTIVE,
                        now,
                        PAYMENT_PROTECTED_STATUSES);

        if (reservedQuantity == null) {
            reservedQuantity = 0L;
        }

        // 8. Calculate available stock
        long availableStock = physicalStock - reservedQuantity;

        if (availableStock < quantity) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Insufficient inventory available");
        }

        // 9. Create reservation
        InventoryReservation reservation = existing;
        if (reservation == null) {
            reservation = new InventoryReservation();
            reservation.setCheckoutAttempt(lockedAttempt);
            reservation.setProductAvailability(availability);
        }
        reservation.setQuantity(quantity);
        reservation.setStatus(ReservationStatus.ACTIVE);

        // 10. Set reservation expiration
        long expirationMillis = 15L * 60L * 1000L;

        Date expiresAt = new Date(now.getTime() + expirationMillis);

        reservation.setExpiresAt(expiresAt);

        // 11. Persist reservation
        InventoryReservation savedReservation =
                inventoryReservationRepository.save(reservation);

        // 12. Update checkout attempt status
        lockedAttempt.setStatus(CheckoutAttemptStatus.RESERVED);

        checkoutAttemptRepository.save(lockedAttempt);

        return savedReservation;
    }
    /**
     * Confirms a reservation after successful payment.
     *
     * Implementation will be added in the next stage.
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public InventoryReservation confirm(Long reservationId)
            throws ServiceException {

        // 1. Validate reservation ID
        if (reservationId == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Reservation ID cannot be null");
        }

        // Read only the association ID so locks can be acquired in the established
        // checkout-attempt -> reservation -> inventory order used by expiry.
        Long checkoutAttemptId =
                inventoryReservationRepository
                        .findCheckoutAttemptIdByReservationId(reservationId);

        if (checkoutAttemptId == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Reservation not found");
        }

        CheckoutAttempt checkoutAttempt =
                checkoutAttemptRepository.findByIdForUpdate(checkoutAttemptId);

        if (checkoutAttempt == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Checkout attempt not found");
        }

        // Lock the reservation only after its checkout attempt.
        InventoryReservation reservation =
                inventoryReservationRepository.findByIdForUpdate(reservationId);

        if (reservation == null
                || reservation.getCheckoutAttempt() == null
                || !checkoutAttemptId.equals(reservation.getCheckoutAttempt().getId())) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Reservation not found");
        }

        // 3. Handle duplicate confirmation
        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            return reservation;
        }

        // 4. Only ACTIVE reservations can be confirmed
        if (reservation.getStatus() != ReservationStatus.ACTIVE) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Reservation is not active");
        }

        // 5. Check expiration
        Date now = new Date();

        if ((reservation.getExpiresAt() == null
                || !reservation.getExpiresAt().after(now))
                && !PAYMENT_PROTECTED_STATUSES.contains(checkoutAttempt.getStatus())) {

            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Reservation has expired");
        }

        // 6. Lock the associated inventory record
        ProductAvailability availability =
                productAvailabilityRepository.findByIdForUpdate(
                        reservation.getProductAvailability().getId());

        if (availability == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Inventory record not found");
        }

        // 7. Read current physical stock
        Integer stock = availability.getProductQuantity();

        int physicalStock = stock == null ? 0 : stock;

        Integer reservedQuantity = reservation.getQuantity();

        if (reservedQuantity == null || reservedQuantity <= 0) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Invalid reservation quantity");
        }

        // 8. Ensure sufficient physical stock exists
        if (physicalStock < reservedQuantity) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Insufficient physical inventory to confirm reservation");
        }

        // 9. Deduct physical stock
        availability.setProductQuantity(
                physicalStock - reservedQuantity);

        productAvailabilityRepository.save(availability);

        // 10. Mark reservation as CONFIRMED
        reservation.setStatus(ReservationStatus.CONFIRMED);

        return inventoryReservationRepository.save(reservation);
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void confirmAll(List<InventoryReservation> reservations)
            throws ServiceException {

        if (reservations == null || reservations.isEmpty()) {
            return;
        }

        // Validate all reservations before processing.
        for (InventoryReservation reservation : reservations) {

            if (reservation == null
                    || reservation.getId() == null
                    || reservation.getProductAvailability() == null
                    || reservation.getProductAvailability().getId() == null) {

                throw new ServiceException(
                        ServiceException.EXCEPTION_VALIDATION,
                        "Invalid reservation in bulk confirmation");
            }
        }

        // Maintain consistent inventory lock ordering.
        List<InventoryReservation> sortedReservations =
                new ArrayList<>(reservations);

        sortedReservations.sort(
                Comparator.comparing(
                        reservation ->
                                reservation.getProductAvailability().getId()));

        // Confirm every reservation within the same transaction.
        for (InventoryReservation reservation : sortedReservations) {
            confirm(reservation.getId());
        }
    }

    /**
     * Releases a reservation after definitive payment failure.
     *
     * Implementation will be added in the next stage.
     */
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public InventoryReservation release(Long reservationId)
            throws ServiceException {

        // 1. Validate reservation ID
        if (reservationId == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Reservation ID cannot be null");
        }

        // 2. Lock the reservation record
        InventoryReservation reservation =
                inventoryReservationRepository.findByIdForUpdate(reservationId);

        if (reservation == null) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    "Reservation not found");
        }

        // 3. Handle duplicate release
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            return reservation;
        }

        // 4. A confirmed reservation cannot be released
        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Confirmed reservation cannot be released");
        }

        // 5. Only ACTIVE reservations can be released
        if (reservation.getStatus() != ReservationStatus.ACTIVE) {
            throw new ServiceException(
                    ServiceException.EXCEPTION_VALIDATION,
                    "Only active reservations can be released");
        }

        // 6. Mark reservation as RELEASED
        reservation.setStatus(ReservationStatus.RELEASED);

        // 7. Persist the status change
        return inventoryReservationRepository.save(reservation);
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void releaseAll(List<InventoryReservation> reservations)
            throws ServiceException {

        if (reservations == null || reservations.isEmpty()) {
            return;
        }

        // Validate all reservations before processing.
        for (InventoryReservation reservation : reservations) {

            if (reservation == null
                    || reservation.getId() == null
                    || reservation.getProductAvailability() == null
                    || reservation.getProductAvailability().getId() == null) {

                throw new ServiceException(
                        ServiceException.EXCEPTION_VALIDATION,
                        "Invalid reservation in bulk release");
            }
        }

        // Maintain consistent reservation lock ordering.
        List<InventoryReservation> sortedReservations =
                new ArrayList<>(reservations);

        sortedReservations.sort(
                Comparator.comparing(
                        reservation ->
                                reservation.getProductAvailability().getId()));

        // Release every reservation within the same transaction.
        for (InventoryReservation reservation : sortedReservations) {
            release(reservation.getId());
        }
    }
    
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int expireReservations() throws ServiceException {

        Date currentTime = new Date();

        // Find reservations that have passed their expiry time.
        List<InventoryReservation> expiredCandidates =
                inventoryReservationRepository
                        .findByStatusAndExpiresAtLessThanEqual(
                                ReservationStatus.ACTIVE,
                                currentTime);

        int expiredCount = 0;

        for (InventoryReservation candidate : expiredCandidates) {

            CheckoutAttempt candidateAttempt = candidate.getCheckoutAttempt();
            if (candidateAttempt == null || candidateAttempt.getId() == null) {
                continue;
            }

            // Use the same attempt-before-reservation lock order as checkout claims.
            CheckoutAttempt attempt = checkoutAttemptRepository.findByIdForUpdate(
                    candidateAttempt.getId());
            if (attempt == null) {
                continue;
            }

            InventoryReservation reservation =
                    inventoryReservationRepository.findByIdForUpdate(
                            candidate.getId());

            if (reservation == null) {
                continue;
            }

            if (reservation.getStatus() != ReservationStatus.ACTIVE) {
                continue;
            }

            Date expiryTime = reservation.getExpiresAt();

            if (expiryTime == null || expiryTime.after(currentTime)) {
                continue;
            }

            if (attempt.getStatus() == null) {
                continue;
            }

            CheckoutAttemptStatus attemptStatus = attempt.getStatus();

            // Never automatically release inventory while payment
            // is processing or its outcome is uncertain.
            if (attemptStatus == CheckoutAttemptStatus.PROCESSING
                    || attemptStatus == CheckoutAttemptStatus.PAYMENT_PENDING
                    || attemptStatus == CheckoutAttemptStatus.CAPTURE_PROCESSING
                    || attemptStatus == CheckoutAttemptStatus.REQUIRES_RECONCILIATION) {

                continue;
            }

            // Only abandoned pre-payment attempts can expire automatically.
            if (attemptStatus != CheckoutAttemptStatus.CREATED
                    && attemptStatus != CheckoutAttemptStatus.RESERVED) {

                continue;
            }

            reservation.setStatus(ReservationStatus.EXPIRED);

            inventoryReservationRepository.save(reservation);

            expiredCount++;
        }

        return expiredCount;
    }
    
}
