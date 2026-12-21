
package com.salesmanager.core.business.services.inventory.checkout;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.merchant.MerchantStore;
import java.util.Map;

public interface CheckoutAttemptService {

    CheckoutAttempt createOrGet(
            String idempotencyKey,
            Long cartId,
            Long customerId,
            MerchantStore merchantStore
    ) throws ServiceException;

    CheckoutAttempt claimForProcessing(Long attemptId)
            throws ServiceException;

    CheckoutAttempt claimForProcessing(
            Long attemptId,
            Map<Long, Integer> expectedInventory)
            throws ServiceException;

    CheckoutAttempt markConfirmed(Long attemptId)
            throws ServiceException;

    CheckoutAttempt markFailed(Long attemptId)
            throws ServiceException;

    CheckoutAttempt markPaymentPending(Long attemptId)
            throws ServiceException;

    CheckoutAttempt markRequiresReconciliation(Long attemptId)
            throws ServiceException;
    
    CheckoutAttempt linkOrder(Long attemptId, Long orderId)
            throws ServiceException;
    
    CheckoutAttempt claimForCapture(Long attemptId)
            throws ServiceException;

    CheckoutAttempt markCaptureRequiresReconciliation(Long attemptId)
            throws ServiceException;
}
