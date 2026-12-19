package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.salesmanager.core.business.utils.ProductPriceUtils;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.catalog.product.price.FinalPrice;
import com.salesmanager.core.model.catalog.product.price.ProductPrice;

class DiscountPriceWhiteBoxTest {

    private static final long DAY = 24L * 60 * 60 * 1000;
    private final ProductPriceUtils utils = new ProductPriceUtils();

    private Date days(Integer d) { return d == null ? null : new Date(System.currentTimeMillis() + d * DAY); }

    private FinalPrice calc(String amount, String special, Integer startDays, Integer endDays, boolean isDefault) throws Exception {
        ProductPrice p = new ProductPrice();
        p.setProductPriceAmount(new BigDecimal(amount));
        if (special != null) { p.setProductPriceSpecialAmount(new BigDecimal(special)); }
        p.setProductPriceSpecialStartDate(days(startDays));
        p.setProductPriceSpecialEndDate(days(endDays));
        p.setDefaultPrice(isDefault);
        Set<ProductPrice> set = new HashSet<>();
        set.add(p);
        ProductAvailability a = new ProductAvailability();
        a.setPrices(set);
        return utils.getFinalPrice(a);
    }

    @Test
    @DisplayName("No special price, no dates: final = original, not discounted")
    void noDiscount() throws Exception {
        FinalPrice fp = calc("100", null, null, null, true);
        assertFalse(fp.isDiscounted());
        assertEquals(0, new BigDecimal("100").compareTo(fp.getFinalPrice()));
        assertEquals("100.00", fp.getStringPrice());
    }

    @ParameterizedTest(name = "special={0} -> {1}% off")
    @CsvSource({ "75,25", "50,50" })
    @DisplayName("Special amount with no dates: percent = 100 - special/price*100")
    void specialWithoutDates_percent(String special, int percent) throws Exception {
        FinalPrice fp = calc("100", special, null, null, true);
        assertTrue(fp.isDiscounted());
        assertEquals(percent, fp.getDiscountPercent());
        assertEquals(0, new BigDecimal(special).compareTo(fp.getFinalPrice()));
        assertEquals(0, new BigDecimal("100").compareTo(fp.getOriginalPrice()));
    }

    @Test
    @DisplayName("Special amount 0 with no dates: no discount (else-branch guard > 0)")
    void specialZero() throws Exception {
        assertFalse(calc("100", "0", null, null, true).isDiscounted());
    }

    @Test
    @DisplayName("Active window (start past, end future): discounted, string price formatted")
    void activeWindow() throws Exception {
        FinalPrice fp = calc("100", "75", -1, 1, true);
        assertTrue(fp.isDiscounted());
        assertEquals("75.00", fp.getStringDiscountedPrice());
    }

    @Test
    @DisplayName("Expired window: original price kept")
    void expiredWindow() throws Exception {
        FinalPrice fp = calc("100", "75", -2, -1, true);
        assertFalse(fp.isDiscounted());
        assertEquals(0, new BigDecimal("100").compareTo(fp.getFinalPrice()));
    }

    @Test
    @DisplayName("Future window (start not reached): no discount")
    void futureWindow() throws Exception {
        assertFalse(calc("100", "75", 1, 2, true).isDiscounted());
    }

    @Test
    @DisplayName("End date only, in the future: discount applies (second block)")
    void endDateOnlyFuture() throws Exception {
        assertTrue(calc("100", "80", null, 1, true).isDiscounted());
    }

    @Test
    @DisplayName("End date only, in the past: no discount")
    void endDateOnlyPast() throws Exception {
        assertFalse(calc("100", "80", null, -1, true).isDiscounted());
    }

    @Test
    @DisplayName("Only a non-default price: falls back to the first other price")
    void onlyNonDefaultPrice() throws Exception {
        FinalPrice fp = calc("100", null, null, null, false);
        assertEquals(0, new BigDecimal("100").compareTo(fp.getFinalPrice()));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: hasDiscount() false but getFinalPrice() discounted when only end date is set")
    void inconsistentWithHasDiscount() throws Exception {
        ProductPrice p = new ProductPrice();
        p.setProductPriceAmount(new BigDecimal("100"));
        p.setProductPriceSpecialAmount(new BigDecimal("80"));
        p.setProductPriceSpecialEndDate(days(1));
        assertFalse(utils.hasDiscount(p));
        assertTrue(calc("100", "80", null, 1, true).isDiscounted());
    }

    @Test
    @DisplayName("FAULT EVIDENCE: active dates but null special amount -> NullPointerException")
    void activeDatesNullSpecial() {
        assertThrows(NullPointerException.class, () -> calc("100", null, -1, 1, true));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: base price 0 + special price -> huge negative percent (divide by zero)")
    void zeroBasePrice() throws Exception {
        assertTrue(calc("0", "10", null, null, true).getDiscountPercent() < 0);
    }

    @Test
    @DisplayName("FAULT EVIDENCE: special price above original is accepted (negative discount)")
    void specialAboveOriginal() throws Exception {
        assertEquals(-50, calc("100", "150", null, null, true).getDiscountPercent());
    }
}