
package com.salesmanager.test.inventory.reservation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.Collection;
import java.util.Date;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.repositories.catalog.product.availability.ProductAvailabilityRepository;
import com.salesmanager.core.business.repositories.inventory.checkout.CheckoutAttemptRepository;
import com.salesmanager.core.business.repositories.inventory.reservation.InventoryReservationRepository;
import com.salesmanager.core.business.services.inventory.reservation.ReservationServiceImpl;
import com.salesmanager.core.model.catalog.product.Product;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttemptStatus;
import com.salesmanager.core.model.inventory.reservation.InventoryReservation;
import com.salesmanager.core.model.inventory.reservation.ReservationStatus;
import com.salesmanager.core.model.merchant.MerchantStore;

@RunWith(MockitoJUnitRunner.class)
public class ReservationServiceTest {

    @Mock
    private ProductAvailabilityRepository productAvailabilityRepository;

    @Mock
    private InventoryReservationRepository inventoryReservationRepository;

    @Mock
    private CheckoutAttemptRepository checkoutAttemptRepository;

    @InjectMocks
    private ReservationServiceImpl reservationService;

    // =========================================================
    // RESERVATION TESTS
    // =========================================================

    /**
     * Test 1:
     * Reservation succeeds when sufficient stock is available.
     */
    @Test
    public void shouldReserveInventoryWhenStockIsAvailable() throws Exception {

        Long availabilityId = 100L;
        Integer requestedQuantity = 4;

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(1L);
        ProductAvailability availability =
                createAvailability(availabilityId, 10, 1L);

        stubReservationContext(checkoutAttempt, availability);

        when(inventoryReservationRepository
                .findByCheckoutAttempt_IdAndProductAvailability_Id(
                        1L, availabilityId))
                .thenReturn(null);

        when(inventoryReservationRepository.sumActiveReservedQuantity(
                eq(availabilityId),
                eq(ReservationStatus.ACTIVE),
                any(Date.class),
                any()))
                .thenReturn(0L);

        when(inventoryReservationRepository.save(any(InventoryReservation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(checkoutAttemptRepository.save(any(CheckoutAttempt.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InventoryReservation reservation = reservationService.reserve(
                checkoutAttempt,
                availabilityId,
                requestedQuantity);

        assertNotNull(reservation);
        assertEquals(Integer.valueOf(4), reservation.getQuantity());
        assertEquals(ReservationStatus.ACTIVE, reservation.getStatus());
        assertNotNull(reservation.getExpiresAt());
        assertEquals(1L, reservation.getCheckoutAttempt().getId().longValue());

        verify(productAvailabilityRepository)
                .findByIdForUpdate(availabilityId);

        verify(inventoryReservationRepository)
                .save(any(InventoryReservation.class));
    }

    /**
     * Test 2:
     * Reservation fails when available stock is insufficient.
     *
     * Physical stock = 10
     * Already reserved = 8
     * New request = 4
     * Available stock = 2
     */
    @Test
    public void shouldRejectReservationWhenStockIsInsufficient() throws Exception {

        Long availabilityId = 101L;

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(2L);
        ProductAvailability availability =
                createAvailability(availabilityId, 10, 2L);

        stubReservationContext(checkoutAttempt, availability);

        when(inventoryReservationRepository
                .findByCheckoutAttempt_IdAndProductAvailability_Id(
                        2L, availabilityId))
                .thenReturn(null);

        when(inventoryReservationRepository.sumActiveReservedQuantity(
                eq(availabilityId),
                eq(ReservationStatus.ACTIVE),
                any(Date.class),
                any()))
                .thenReturn(8L);

        try {

            reservationService.reserve(
                    checkoutAttempt,
                    availabilityId,
                    4);

            fail("Expected ServiceException because stock is insufficient");

        } catch (ServiceException exception) {

            assertEquals(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    exception.getExceptionType());
        }

        verify(inventoryReservationRepository, never())
                .save(any(InventoryReservation.class));
    }

    /**
     * Test 3:
     * Duplicate request returns the existing reservation.
     */
    @Test
    public void shouldReturnExistingReservationForDuplicateRequest()
            throws Exception {

        Long availabilityId = 102L;

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(3L);
        ProductAvailability availability =
                createAvailability(availabilityId, 10, 3L);

        InventoryReservation existingReservation =
                createReservation(
                        500L,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.ACTIVE,
                        futureDate());

        stubReservationContext(checkoutAttempt, availability);

        when(inventoryReservationRepository
                .findByCheckoutAttempt_IdAndProductAvailability_Id(
                        3L, availabilityId))
                .thenReturn(existingReservation);

        InventoryReservation result = reservationService.reserve(
                checkoutAttempt,
                availabilityId,
                4);

        assertNotNull(result);
        assertSame(existingReservation, result);

        verify(inventoryReservationRepository, never())
                .save(any(InventoryReservation.class));

        verify(inventoryReservationRepository, never())
                .sumActiveReservedQuantity(
                        eq(availabilityId),
                        eq(ReservationStatus.ACTIVE),
                        any(Date.class),
                        any());
    }

    // =========================================================
    // CONFIRMATION TESTS
    // =========================================================

    /**
     * Test 4:
     * Successful confirmation deducts physical stock and changes
     * reservation status to CONFIRMED.
     *
     * Physical stock = 10
     * Reserved quantity = 4
     * Expected physical stock = 6
     */
    @Test
    public void shouldConfirmReservationAndDeductPhysicalStock()
            throws Exception {

        Long reservationId = 200L;
        Long availabilityId = 103L;

        ProductAvailability availability =
                createAvailability(availabilityId, 10, 4L);

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(4L);

        InventoryReservation reservation =
                createReservation(
                        reservationId,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.ACTIVE,
                        futureDate());

        when(inventoryReservationRepository.findCheckoutAttemptIdByReservationId(reservationId))
                .thenReturn(4L);
        when(checkoutAttemptRepository.findByIdForUpdate(4L))
                .thenReturn(checkoutAttempt);
        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);

        when(productAvailabilityRepository.findByIdForUpdate(availabilityId))
                .thenReturn(availability);

        when(productAvailabilityRepository.save(availability))
                .thenReturn(availability);

        when(inventoryReservationRepository.save(reservation))
                .thenReturn(reservation);

        InventoryReservation result =
                reservationService.confirm(reservationId);

        assertNotNull(result);

        assertEquals(
                Integer.valueOf(6),
                availability.getProductQuantity());

        assertEquals(
                ReservationStatus.CONFIRMED,
                result.getStatus());

        verify(productAvailabilityRepository)
                .save(availability);

        verify(inventoryReservationRepository)
                .save(reservation);
    }

    /**
     * Test 5:
     * Duplicate confirmation must not deduct stock twice.
     */
    @Test
    public void shouldNotDeductStockAgainForDuplicateConfirmation()
            throws Exception {

        Long reservationId = 201L;
        Long availabilityId = 104L;

        ProductAvailability availability =
                createAvailability(availabilityId, 6, 5L);

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(5L);

        InventoryReservation reservation =
                createReservation(
                        reservationId,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.CONFIRMED,
                        futureDate());

        when(inventoryReservationRepository.findCheckoutAttemptIdByReservationId(reservationId))
                .thenReturn(5L);
        when(checkoutAttemptRepository.findByIdForUpdate(5L))
                .thenReturn(checkoutAttempt);
        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);

        InventoryReservation result =
                reservationService.confirm(reservationId);

        assertNotNull(result);

        assertEquals(
                Integer.valueOf(6),
                availability.getProductQuantity());

        assertEquals(
                ReservationStatus.CONFIRMED,
                result.getStatus());

        verify(productAvailabilityRepository, never())
                .findByIdForUpdate(availabilityId);

        verify(productAvailabilityRepository, never())
                .save(any(ProductAvailability.class));

        verify(inventoryReservationRepository, never())
                .save(any(InventoryReservation.class));
    }

    /**
     * Test 6:
     * An expired reservation cannot be confirmed.
     */
    @Test
    public void shouldRejectConfirmationOfExpiredReservation()
            throws Exception {

        Long reservationId = 202L;
        Long availabilityId = 105L;

        ProductAvailability availability =
                createAvailability(availabilityId, 10, 6L);

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(6L);

        InventoryReservation reservation =
                createReservation(
                        reservationId,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.ACTIVE,
                        pastDate());

        when(inventoryReservationRepository.findCheckoutAttemptIdByReservationId(reservationId))
                .thenReturn(6L);
        when(checkoutAttemptRepository.findByIdForUpdate(6L))
                .thenReturn(checkoutAttempt);
        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);

        try {

            reservationService.confirm(reservationId);

            fail("Expected ServiceException because reservation has expired");

        } catch (ServiceException exception) {

            assertEquals(
                    ServiceException.EXCEPTION_VALIDATION,
                    exception.getExceptionType());
        }

        verify(productAvailabilityRepository, never())
                .save(any(ProductAvailability.class));
    }

    @Test
    public void shouldConfirmExpiredReservationForProtectedPaymentAttemptOnce()
            throws Exception {

        Long reservationId = 204L;
        Long availabilityId = 107L;
        ProductAvailability availability =
                createAvailability(availabilityId, 10, 8L);
        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(8L);
        checkoutAttempt.setStatus(CheckoutAttemptStatus.CAPTURE_PROCESSING);
        InventoryReservation reservation = createReservation(
                reservationId, availability, checkoutAttempt, 4,
                ReservationStatus.ACTIVE, pastDate());

        when(inventoryReservationRepository.findCheckoutAttemptIdByReservationId(reservationId))
                .thenReturn(8L);
        when(checkoutAttemptRepository.findByIdForUpdate(8L))
                .thenReturn(checkoutAttempt);
        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);
        when(productAvailabilityRepository.findByIdForUpdate(availabilityId))
                .thenReturn(availability);
        when(productAvailabilityRepository.save(availability))
                .thenReturn(availability);
        when(inventoryReservationRepository.save(reservation))
                .thenReturn(reservation);

        InventoryReservation firstConfirmation =
                reservationService.confirm(reservationId);
        InventoryReservation repeatedConfirmation =
                reservationService.confirm(reservationId);

        assertSame(reservation, firstConfirmation);
        assertSame(reservation, repeatedConfirmation);
        assertEquals(Integer.valueOf(6), availability.getProductQuantity());
        assertEquals(ReservationStatus.CONFIRMED, reservation.getStatus());
        verify(productAvailabilityRepository, org.mockito.Mockito.times(1))
                .save(availability);
    }

    /**
     * Test 7:
     * A RELEASED reservation cannot be confirmed.
     */
    @Test
    public void shouldRejectConfirmationOfReleasedReservation()
            throws Exception {

        Long reservationId = 203L;
        Long availabilityId = 106L;

        ProductAvailability availability =
                createAvailability(availabilityId, 10, 7L);

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(7L);

        InventoryReservation reservation =
                createReservation(
                        reservationId,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.RELEASED,
                        futureDate());

        when(inventoryReservationRepository.findCheckoutAttemptIdByReservationId(reservationId))
                .thenReturn(7L);
        when(checkoutAttemptRepository.findByIdForUpdate(7L))
                .thenReturn(checkoutAttempt);
        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);

        try {

            reservationService.confirm(reservationId);

            fail("Expected ServiceException because reservation was released");

        } catch (ServiceException exception) {

            assertEquals(
                    ServiceException.EXCEPTION_VALIDATION,
                    exception.getExceptionType());
        }

        verify(productAvailabilityRepository, never())
                .save(any(ProductAvailability.class));
    }

    // =========================================================
    // RELEASE TESTS
    // =========================================================

    /**
     * Test 8:
     * An ACTIVE reservation should become RELEASED.
     */
    @Test
    public void shouldReleaseActiveReservation() throws Exception {

        Long reservationId = 300L;
        Long availabilityId = 107L;

        ProductAvailability availability =
                createAvailability(availabilityId, 10, 8L);

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(8L);

        InventoryReservation reservation =
                createReservation(
                        reservationId,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.ACTIVE,
                        futureDate());

        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);

        when(inventoryReservationRepository.save(reservation))
                .thenReturn(reservation);

        InventoryReservation result =
                reservationService.release(reservationId);

        assertNotNull(result);

        assertEquals(
                ReservationStatus.RELEASED,
                result.getStatus());

        assertEquals(
                Integer.valueOf(10),
                availability.getProductQuantity());

        verify(inventoryReservationRepository).save(reservation);

        verify(productAvailabilityRepository, never())
                .save(any(ProductAvailability.class));
    }

    /**
     * Test 9:
     * Releasing an already RELEASED reservation should be idempotent.
     */
    @Test
    public void shouldReturnExistingReservationWhenReleasedAgain()
            throws Exception {

        Long reservationId = 301L;
        Long availabilityId = 108L;

        ProductAvailability availability =
                createAvailability(availabilityId, 10, 9L);

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(9L);

        InventoryReservation reservation =
                createReservation(
                        reservationId,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.RELEASED,
                        futureDate());

        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);

        InventoryReservation result =
                reservationService.release(reservationId);

        assertNotNull(result);

        assertSame(reservation, result);

        assertEquals(
                ReservationStatus.RELEASED,
                result.getStatus());

        verify(inventoryReservationRepository, never())
                .save(any(InventoryReservation.class));

        verify(productAvailabilityRepository, never())
                .save(any(ProductAvailability.class));
    }

    /**
     * Test 10:
     * A CONFIRMED reservation cannot be released.
     */
    @Test
    public void shouldRejectReleaseOfConfirmedReservation()
            throws Exception {

        Long reservationId = 302L;
        Long availabilityId = 109L;

        ProductAvailability availability =
                createAvailability(availabilityId, 6, 10L);

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(10L);

        InventoryReservation reservation =
                createReservation(
                        reservationId,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.CONFIRMED,
                        futureDate());

        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);

        try {

            reservationService.release(reservationId);

            fail("Expected ServiceException because reservation is confirmed");

        } catch (ServiceException exception) {

            assertEquals(
                    ServiceException.EXCEPTION_VALIDATION,
                    exception.getExceptionType());
        }

        verify(inventoryReservationRepository, never())
                .save(any(InventoryReservation.class));

        verify(productAvailabilityRepository, never())
                .save(any(ProductAvailability.class));
    }

    /**
     * Test 11:
     * A null reservation ID must be rejected.
     */
    @Test
    public void shouldRejectReleaseWhenReservationIdIsNull()
            throws Exception {

        try {

            reservationService.release(null);

            fail("Expected ServiceException because reservation ID is null");

        } catch (ServiceException exception) {

            assertEquals(
                    ServiceException.EXCEPTION_VALIDATION,
                    exception.getExceptionType());
        }

        verify(inventoryReservationRepository, never())
                .findByIdForUpdate(any(Long.class));

        verify(inventoryReservationRepository, never())
                .save(any(InventoryReservation.class));
    }

    // =========================================================
    // EXPIRATION TESTS
    // =========================================================

    /**
     * Test 12:
     * An overdue ACTIVE reservation should become EXPIRED.
     */
    @Test
    public void shouldExpireOverdueActiveReservation() throws Exception {

        Long reservationId = 400L;
        Long availabilityId = 400L;

        ProductAvailability availability =
                createAvailability(availabilityId, 10, 11L);

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(11L);

        InventoryReservation reservation =
                createReservation(
                        reservationId,
                        availability,
                        checkoutAttempt,
                        4,
                        ReservationStatus.ACTIVE,
                        pastDate());

        when(inventoryReservationRepository
                .findByStatusAndExpiresAtLessThanEqual(
                        eq(ReservationStatus.ACTIVE),
                        any(Date.class)))
                .thenReturn(Arrays.asList(reservation));

        when(checkoutAttemptRepository.findByIdForUpdate(checkoutAttempt.getId()))
                .thenReturn(checkoutAttempt);

        when(inventoryReservationRepository.findByIdForUpdate(reservationId))
                .thenReturn(reservation);

        when(inventoryReservationRepository.save(reservation))
                .thenReturn(reservation);

        int expiredCount = reservationService.expireReservations();

        assertEquals(1, expiredCount);

        assertEquals(
                ReservationStatus.EXPIRED,
                reservation.getStatus());

        verify(inventoryReservationRepository).save(reservation);
    }

    /**
     * Test 13:
     * No reservations should expire when there are no overdue candidates.
     */
    @Test
    public void shouldNotExpireReservationsWhenNoneAreOverdue()
            throws Exception {

        when(inventoryReservationRepository
                .findByStatusAndExpiresAtLessThanEqual(
                        eq(ReservationStatus.ACTIVE),
                        any(Date.class)))
                .thenReturn(Collections.emptyList());

        int expiredCount = reservationService.expireReservations();

        assertEquals(0, expiredCount);

        verify(inventoryReservationRepository, never())
                .save(any(InventoryReservation.class));
    }
    
    @Test
    public void shouldRejectExistingReservationWhenRequestedQuantityDiffers()
            throws Exception {

        Long availabilityId = 110L;

        CheckoutAttempt checkoutAttempt = createCheckoutAttempt(11L);

        ProductAvailability availability =
                createAvailability(availabilityId, 10, 11L);

        // Existing reservation: quantity = 2.
        InventoryReservation existingReservation =
                createReservation(
                        510L,
                        availability,
                        checkoutAttempt,
                        2,
                        ReservationStatus.ACTIVE,
                        futureDate());

        stubReservationContext(checkoutAttempt, availability);

        when(inventoryReservationRepository
                .findByCheckoutAttempt_IdAndProductAvailability_Id(
                        checkoutAttempt.getId(),
                        availabilityId))
                .thenReturn(existingReservation);

        // Request 5, although only 2 were originally reserved.
        boolean rejected = false;

        try {

            reservationService.reserve(
                    checkoutAttempt,
                    availabilityId,
                    5);

        } catch (ServiceException exception) {

            rejected = true;
        }

        assertEquals(
                "Different requested quantity must be rejected",
                true,
                rejected);

        verify(inventoryReservationRepository, never())
                .save(any(InventoryReservation.class));
    }

    @Test
    public void shouldReactivateExpiredReservationForSameEligibleAttempt()
            throws Exception {

        Long availabilityId = 700L;
        CheckoutAttempt attempt = createCheckoutAttempt(70L);
        attempt.setStatus(CheckoutAttemptStatus.RESERVED);
        ProductAvailability availability = createAvailability(availabilityId, 5, 70L);
        InventoryReservation existing = createReservation(
                701L, availability, attempt, 2, ReservationStatus.ACTIVE, pastDate());

        stubReservationContext(attempt, availability);
        when(inventoryReservationRepository
                .findByCheckoutAttempt_IdAndProductAvailability_Id(70L, availabilityId))
                .thenReturn(existing);
        when(inventoryReservationRepository.sumActiveReservedQuantity(
                eq(availabilityId), eq(ReservationStatus.ACTIVE), any(Date.class), any()))
                .thenReturn(0L);
        when(inventoryReservationRepository.save(existing)).thenReturn(existing);
        when(checkoutAttemptRepository.save(attempt)).thenReturn(attempt);

        InventoryReservation result = reservationService.reserve(attempt, availabilityId, 2);

        assertSame(existing, result);
        assertEquals(ReservationStatus.ACTIVE, result.getStatus());
        assertEquals(Integer.valueOf(2), result.getQuantity());
        assertNotNull(result.getExpiresAt());
        assertEquals(true, result.getExpiresAt().after(new Date()));
    }

    @Test
    public void shouldPassPaymentProtectedStatesToReservationAggregate()
            throws Exception {

        Long availabilityId = 702L;
        CheckoutAttempt attempt = createCheckoutAttempt(71L);
        ProductAvailability availability = createAvailability(availabilityId, 1, 71L);
        stubReservationContext(attempt, availability);
        when(inventoryReservationRepository
                .findByCheckoutAttempt_IdAndProductAvailability_Id(71L, availabilityId))
                .thenReturn(null);
        when(inventoryReservationRepository.sumActiveReservedQuantity(
                eq(availabilityId), eq(ReservationStatus.ACTIVE), any(Date.class), any()))
                .thenReturn(1L);

        try {
            reservationService.reserve(attempt, availabilityId, 1);
            fail("Expected protected reservation to consume available stock");
        } catch (ServiceException exception) {
            assertEquals(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    exception.getExceptionType());
        }

        org.mockito.ArgumentCaptor<Collection> statuses =
                org.mockito.ArgumentCaptor.forClass(Collection.class);
        verify(inventoryReservationRepository).sumActiveReservedQuantity(
                eq(availabilityId), eq(ReservationStatus.ACTIVE), any(Date.class),
                statuses.capture());
        assertEquals(true, statuses.getValue().contains(CheckoutAttemptStatus.PROCESSING));
        assertEquals(true, statuses.getValue().contains(CheckoutAttemptStatus.PAYMENT_PENDING));
        assertEquals(true, statuses.getValue().contains(CheckoutAttemptStatus.CAPTURE_PROCESSING));
        assertEquals(true, statuses.getValue().contains(CheckoutAttemptStatus.REQUIRES_RECONCILIATION));
    }

    @Test
    public void shouldNotReactivateReleasedReservation()
            throws Exception {

        Long availabilityId = 703L;
        CheckoutAttempt attempt = createCheckoutAttempt(72L);
        attempt.setStatus(CheckoutAttemptStatus.RESERVED);
        ProductAvailability availability = createAvailability(availabilityId, 5, 72L);
        InventoryReservation released = createReservation(
                704L, availability, attempt, 1, ReservationStatus.RELEASED, pastDate());
        stubReservationContext(attempt, availability);
        when(inventoryReservationRepository
                .findByCheckoutAttempt_IdAndProductAvailability_Id(72L, availabilityId))
                .thenReturn(released);

        try {
            reservationService.reserve(attempt, availabilityId, 1);
            fail("Released reservations must not be reactivated");
        } catch (ServiceException expected) {
            assertEquals(ServiceException.EXCEPTION_VALIDATION,
                    expected.getExceptionType());
        }

        verify(inventoryReservationRepository, never()).save(any(InventoryReservation.class));
    }

    // =========================================================
    // TEST FIXTURES / HELPER METHODS
    // =========================================================

    private CheckoutAttempt createCheckoutAttempt(Long attemptId) {

        MerchantStore store = new MerchantStore();
        store.setId(1);

        CheckoutAttempt checkoutAttempt = new CheckoutAttempt();
        checkoutAttempt.setId(attemptId);
        checkoutAttempt.setMerchantStore(store);
        checkoutAttempt.setStatus(CheckoutAttemptStatus.CREATED);

        return checkoutAttempt;
    }

    private ProductAvailability createAvailability(
            Long availabilityId,
            Integer stock,
            Long productId) {

        MerchantStore store = new MerchantStore();
        store.setId(1);

        Product product = new Product();
        product.setId(productId);
        product.setMerchantStore(store);

        ProductAvailability availability = new ProductAvailability();
        availability.setId(availabilityId);
        availability.setProduct(product);
        availability.setMerchantStore(store);
        availability.setProductQuantity(stock);

        return availability;
    }

    private void stubReservationContext(
            CheckoutAttempt checkoutAttempt,
            ProductAvailability availability) {

        when(checkoutAttemptRepository.findByIdForUpdate(
                checkoutAttempt.getId()))
                .thenReturn(checkoutAttempt);

        when(productAvailabilityRepository.findByIdForUpdate(
                availability.getId()))
                .thenReturn(availability);
    }

    private InventoryReservation createReservation(
            Long reservationId,
            ProductAvailability availability,
            CheckoutAttempt checkoutAttempt,
            Integer quantity,
            ReservationStatus status,
            Date expiresAt) {

        InventoryReservation reservation = new InventoryReservation();

        reservation.setId(reservationId);
        reservation.setCheckoutAttempt(checkoutAttempt);
        reservation.setProductAvailability(availability);
        reservation.setQuantity(quantity);
        reservation.setStatus(status);
        reservation.setExpiresAt(expiresAt);

        return reservation;
    }

    private Date futureDate() {
        return new Date(System.currentTimeMillis() + 10 * 60 * 1000L);
    }

    private Date pastDate() {
        return new Date(System.currentTimeMillis() - 10 * 60 * 1000L);
    }
}
