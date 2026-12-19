package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.Date;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.salesmanager.core.business.utils.ProductPriceUtils;
import com.salesmanager.core.model.catalog.product.price.ProductPrice;

class ProductPriceUtilsWhiteBoxTest {

    private static final long DAY = 24L * 60 * 60 * 1000;
    private ProductPriceUtils utils;

    @BeforeEach
    void setUp() { utils = new ProductPriceUtils(); }

    @AfterEach
    void tearDown() { utils = null; }

    private Date daysFromNow(Integer d) {
        return d == null ? null : new Date(System.currentTimeMillis() + d * DAY);
    }

    // ---------- getStringAmount ----------
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "12.5,12.50", "0,0.00", "'1234.5','1,234.50'" })
    @DisplayName("getStringAmount formats to 2 decimals with grouping")
    void getStringAmount_formats(String in, String expected) {
        assertEquals(expected, utils.getStringAmount(new BigDecimal(in)));
    }

    @Test
    @DisplayName("getStringAmount(null) returns empty string (null branch)")
    void getStringAmount_null() {
        assertEquals("", utils.getStringAmount(null));
    }

    // ---------- getAmount ----------
    @ParameterizedTest(name = "\"{0}\" parses to {1}")
    @CsvSource({ "100,100", "10.50,10.50", "'1,234.50',1234.50" })
    @DisplayName("getAmount accepts integer and 2-decimal formats")
    void getAmount_valid(String in, String expected) throws Exception {
        assertEquals(0, new BigDecimal(expected).compareTo(utils.getAmount(in)));
    }

    @ParameterizedTest(name = "\"{0}\" is rejected")
    @CsvSource({ "abc", "''", "-5", "12.345" })
    @DisplayName("getAmount rejects non-numeric, empty, negative and 3-decimal input")
    void getAmount_invalid(String in) {
        assertThrows(Exception.class, () -> utils.getAmount(in));
    }

    @Test
    @DisplayName("getAmount(null) throws NullPointerException (no null guard)")
    void getAmount_null() {
        assertThrows(NullPointerException.class, () -> utils.getAmount(null));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: amount above Integer.MAX_VALUE is rejected by parseInt validation")
    void getAmount_largeAmountRejected() {
        assertThrows(Exception.class, () -> utils.getAmount("99999999999"));
    }

    // ---------- hasDiscount: branch matrix ----------
    @ParameterizedTest(name = "start={0}d end={1}d -> {2}")
    @CsvSource({ ",,false", "-1,1,true", "-2,-1,false", "1,2,false", ",1,false", "-1,,false" })
    @DisplayName("hasDiscount branch matrix (start/end date combinations)")
    void hasDiscount_branchMatrix(Integer startDays, Integer endDays, boolean expected) {
        ProductPrice p = new ProductPrice();
        p.setProductPriceSpecialStartDate(daysFromNow(startDays));
        p.setProductPriceSpecialEndDate(daysFromNow(endDays));
        assertEquals(expected, utils.hasDiscount(p));
    }
}