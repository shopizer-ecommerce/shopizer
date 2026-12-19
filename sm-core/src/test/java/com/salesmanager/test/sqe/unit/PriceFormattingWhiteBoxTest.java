package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.salesmanager.core.business.utils.ProductPriceUtils;
import com.salesmanager.core.model.merchant.MerchantStore;
import com.salesmanager.core.model.order.orderproduct.OrderProduct;
import com.salesmanager.core.model.reference.country.Country;
import com.salesmanager.core.model.reference.language.Language;

@SuppressWarnings("deprecation")
class PriceFormattingWhiteBoxTest {

    private ProductPriceUtils utils;
    private MerchantStore store;
    private com.salesmanager.core.model.reference.currency.Currency usd;

    @BeforeEach
    void setUp() {
        utils = new ProductPriceUtils();
        usd = new com.salesmanager.core.model.reference.currency.Currency();
        usd.setCurrency(java.util.Currency.getInstance("USD"));
        store = new MerchantStore();
        store.setCurrency(usd);
    }

    @Test
    @DisplayName("getAdminFormatedAmount: null -> empty, value -> 2 decimals")
    void adminFormatted() throws Exception {
        assertEquals("", utils.getAdminFormatedAmount(store, null));
        assertEquals("12.50", utils.getAdminFormatedAmount(store, new BigDecimal("12.5")));
    }

    @Test
    @DisplayName("getAdminFormatedAmountWithCurrency: null -> empty, value -> 2 decimals")
    void adminWithCurrency() throws Exception {
        assertEquals("", utils.getAdminFormatedAmountWithCurrency(store, null));
        assertEquals("12.50", utils.getAdminFormatedAmountWithCurrency(store, new BigDecimal("12.5")));
    }

    @Test
    @DisplayName("getFormatedAmountWithCurrency(locale, currency, amount): null and US formatting")
    void localeCurrency() throws Exception {
        assertEquals("", utils.getFormatedAmountWithCurrency(Locale.US, usd, null));
        assertEquals("$1,234.50", utils.getFormatedAmountWithCurrency(Locale.US, usd, new BigDecimal("1234.5")));
    }

    @Test
    @DisplayName("getFormatedAmountWithCurrency(currency, amount): null amount -> empty, value -> grouped")
    void currencyOnly() throws Exception {
        assertEquals("", utils.getFormatedAmountWithCurrency(usd, null));
        assertEquals("1,234.50", utils.getFormatedAmountWithCurrency(usd, new BigDecimal("1234.5")));
    }

    @Test
    @DisplayName("getFormatedAmountWithCurrency(currency, amount): currency without java.util.Currency is rejected")
    void currencyOnly_missingJavaCurrency() {
        com.salesmanager.core.model.reference.currency.Currency empty =
                new com.salesmanager.core.model.reference.currency.Currency();
        assertThrows(Exception.class, () -> utils.getFormatedAmountWithCurrency(empty, new BigDecimal("1")));
    }

    @Test
    @DisplayName("getFormatedAmountWithCurrency(store, amount, locale): formats with the locale")
    void storeLocale() throws Exception {
        assertEquals("1,234.50", utils.getFormatedAmountWithCurrency(store, new BigDecimal("1234.5"), Locale.US));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: store/locale overload has no null guard, unlike its siblings")
    void storeLocale_nullAmount() {
        assertThrows(Exception.class, () -> utils.getFormatedAmountWithCurrency(store, null, Locale.US));
    }

    @Test
    @DisplayName("getStoreFormatedAmountWithCurrency: null amount -> empty")
    void storeFormatted_null() throws Exception {
        assertEquals("", utils.getStoreFormatedAmountWithCurrency(store, null));
    }

    @Test
    @DisplayName("getStoreFormatedAmountWithCurrency: national format uses the store locale")
    void storeFormatted_national() throws Exception {
        Language en = new Language();
        en.setCode("en");
        Country us = new Country();
        us.setIsoCode("US");
        store.setDefaultLanguage(en);
        store.setCountry(us);
        store.setCurrencyFormatNational(true);
        assertEquals("$1,234.50", utils.getStoreFormatedAmountWithCurrency(store, new BigDecimal("1234.5")));
    }

    @Test
    @DisplayName("getStoreFormatedAmountWithCurrency: incomplete store falls back to defaults (catch branch)")
    void storeFormatted_incompleteStoreFallsBack() throws Exception {
        MerchantStore bare = new MerchantStore();
        String s = utils.getStoreFormatedAmountWithCurrency(bare, new BigDecimal("5"));
        assertNotNull(s);
        assertFalse(s.isEmpty());
    }

    @Test
    @DisplayName("getOrderProductTotalPrice multiplies one-time charge by quantity")
    void orderProductTotal() {
        OrderProduct op = new OrderProduct();
        op.setOneTimeCharge(new BigDecimal("10.50"));
        op.setProductQuantity(3);
        assertEquals(0, new BigDecimal("31.50").compareTo(utils.getOrderProductTotalPrice(store, op)));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: getOrderProductTotalPrice with null one-time charge -> NullPointerException")
    void orderProductTotal_nullCharge() {
        OrderProduct op = new OrderProduct();
        op.setProductQuantity(3);
        assertThrows(NullPointerException.class, () -> utils.getOrderProductTotalPrice(store, op));
    }
}