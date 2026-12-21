package com.salesmanager.test.inventory.checkout;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.repositories.inventory.checkout.CheckoutAttemptRepository;
import com.salesmanager.core.business.services.inventory.checkout.CheckoutAttemptServiceImpl;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttemptStatus;
import com.salesmanager.core.model.merchant.MerchantStore;

@RunWith(MockitoJUnitRunner.class)
public class CheckoutAttemptServiceTest {

    @Mock
    private CheckoutAttemptRepository checkoutAttemptRepository;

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
}