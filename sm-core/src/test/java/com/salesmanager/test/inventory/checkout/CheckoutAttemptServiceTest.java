package com.salesmanager.test.inventory.checkout;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.dao.DataIntegrityViolationException;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.repositories.inventory.checkout.CheckoutAttemptRepository;
import com.salesmanager.core.business.repositories.inventory.reservation.InventoryReservationRepository;
import com.salesmanager.core.business.services.inventory.checkout.CheckoutAttemptServiceImpl;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttemptStatus;
import com.salesmanager.core.model.merchant.MerchantStore;

@RunWith(MockitoJUnitRunner.class)
public class CheckoutAttemptServiceTest {

    @Mock
    private CheckoutAttemptRepository checkoutAttemptRepository;

    @Mock
    private InventoryReservationRepository inventoryReservationRepository;

    @InjectMocks
    private CheckoutAttemptServiceImpl checkoutAttemptService;

    private MerchantStore merchantStore;

    @Before
    public void setUp() {
        merchantStore = new MerchantStore();
        merchantStore.setId(1);
    }

    @Test
    public void shouldCreateNewCheckoutAttempt() throws Exception {

        when(checkoutAttemptRepository
                .findByIdempotencyKeyAndMerchantStore_Id("KEY-001", 1))
                .thenReturn(null);

        when(checkoutAttemptRepository.saveAndFlush(any(CheckoutAttempt.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CheckoutAttempt result = checkoutAttemptService.createOrGet(
                "KEY-001", 10L, 5L, merchantStore);

        assertNotNull(result);
        assertEquals("KEY-001", result.getIdempotencyKey());
        assertEquals(Long.valueOf(10L), result.getCartId());
        assertEquals(Long.valueOf(5L), result.getCustomerId());
        assertEquals(CheckoutAttemptStatus.CREATED, result.getStatus());

        verify(checkoutAttemptRepository).saveAndFlush(any(CheckoutAttempt.class));
    }

    @Test
    public void shouldReturnExistingAttemptForDuplicateRequest() throws Exception {

        CheckoutAttempt existing = new CheckoutAttempt();
        existing.setIdempotencyKey("KEY-002");
        existing.setCartId(10L);
        existing.setCustomerId(5L);
        existing.setMerchantStore(merchantStore);
        existing.setStatus(CheckoutAttemptStatus.CREATED);

        when(checkoutAttemptRepository
                .findByIdempotencyKeyAndMerchantStore_Id("KEY-002", 1))
                .thenReturn(existing);

        CheckoutAttempt result = checkoutAttemptService.createOrGet(
                "KEY-002", 10L, 5L, merchantStore);

        assertSame(existing, result);

        verify(checkoutAttemptRepository, never())
                .saveAndFlush(any(CheckoutAttempt.class));
    }

    @Test
    public void shouldRejectSameKeyForDifferentCheckout() throws Exception {

        CheckoutAttempt existing = new CheckoutAttempt();
        existing.setIdempotencyKey("KEY-003");
        existing.setCartId(10L);
        existing.setCustomerId(5L);
        existing.setMerchantStore(merchantStore);

        when(checkoutAttemptRepository
                .findByIdempotencyKeyAndMerchantStore_Id("KEY-003", 1))
                .thenReturn(existing);

        try {
            checkoutAttemptService.createOrGet(
                    "KEY-003", 20L, 8L, merchantStore);
            fail("Expected ServiceException");
        } catch (ServiceException exception) {
            assertEquals(
                    ServiceException.EXCEPTION_VALIDATION,
                    exception.getExceptionType());
        }

        verify(checkoutAttemptRepository, never())
                .saveAndFlush(any(CheckoutAttempt.class));
    }

    @Test
    public void shouldReloadWinningAttemptAfterConcurrentUniqueKeyInsert()
            throws Exception {

        CheckoutAttempt winner = new CheckoutAttempt();
        winner.setIdempotencyKey("KEY-RACE");
        winner.setCartId(10L);
        winner.setCustomerId(5L);
        winner.setMerchantStore(merchantStore);

        when(checkoutAttemptRepository
                .findByIdempotencyKeyAndMerchantStore_Id("KEY-RACE", 1))
                .thenReturn(null, winner);
        when(checkoutAttemptRepository.saveAndFlush(any(CheckoutAttempt.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        CheckoutAttempt result = checkoutAttemptService.createOrGet(
                "KEY-RACE", 10L, 5L, merchantStore);

        assertSame(winner, result);
        verify(checkoutAttemptRepository, times(2))
                .findByIdempotencyKeyAndMerchantStore_Id("KEY-RACE", 1);
    }

    @Test
    public void shouldRejectPhysicalCheckoutWithoutCompleteReservations()
            throws Exception {

        CheckoutAttempt attempt = new CheckoutAttempt();
        attempt.setId(20L);
        attempt.setStatus(CheckoutAttemptStatus.CREATED);
        when(checkoutAttemptRepository.findByIdForUpdate(20L))
                .thenReturn(attempt);
        when(inventoryReservationRepository.findByCheckoutAttemptIdForUpdate(20L))
                .thenReturn(Collections.emptyList());

        Map<Long, Integer> expectedInventory = new HashMap<>();
        expectedInventory.put(100L, 2);

        try {
            checkoutAttemptService.claimForProcessing(20L, expectedInventory);
            fail("Expected incomplete physical inventory reservations to fail");
        } catch (ServiceException exception) {
            assertEquals(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    exception.getExceptionType());
        }

        assertEquals(CheckoutAttemptStatus.CREATED, attempt.getStatus());
        verify(checkoutAttemptRepository, never())
                .saveAndFlush(any(CheckoutAttempt.class));
    }

    @Test
    public void shouldAllowVirtualOnlyCheckoutWithoutReservations()
            throws Exception {

        CheckoutAttempt attempt = new CheckoutAttempt();
        attempt.setId(21L);
        attempt.setStatus(CheckoutAttemptStatus.CREATED);
        when(checkoutAttemptRepository.findByIdForUpdate(21L))
                .thenReturn(attempt);
        when(inventoryReservationRepository.findByCheckoutAttemptIdForUpdate(21L))
                .thenReturn(Collections.emptyList());
        when(checkoutAttemptRepository.saveAndFlush(attempt)).thenReturn(attempt);

        CheckoutAttempt result = checkoutAttemptService.claimForProcessing(
                21L, Collections.emptyMap());

        assertSame(attempt, result);
        assertEquals(CheckoutAttemptStatus.PROCESSING, result.getStatus());
    }
}
