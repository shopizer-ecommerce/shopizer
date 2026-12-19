package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.utils.ProductPriceUtils;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;

class FinalPriceWhiteBoxTest {

    private final ProductPriceUtils utils = new ProductPriceUtils();

    @Test
    @DisplayName("Empty price set -> ServiceException (finalPrice == null branch)")
    void emptyPrices_throwsServiceException() {
        ProductAvailability a = new ProductAvailability();
        a.setPrices(new HashSet<>());
        assertThrows(ServiceException.class, () -> utils.getFinalPrice(a));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: null price set -> NullPointerException instead of ServiceException")
    void nullPrices_throwsNpe() {
        ProductAvailability a = new ProductAvailability();
        a.setPrices(null);
        assertThrows(NullPointerException.class, () -> utils.getFinalPrice(a));
    }
}