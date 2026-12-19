package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.salesmanager.core.business.utils.ProductPriceUtils;
import com.salesmanager.core.model.catalog.product.Product;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.catalog.product.price.ProductPrice;
import com.salesmanager.core.model.catalog.product.variant.ProductVariant;

class PriceLookupWhiteBoxTest {

    private ProductPriceUtils utils;

    @BeforeEach
    void setUp() { utils = new ProductPriceUtils(); }

    private ProductPrice price(String amount, boolean isDefault) {
        ProductPrice p = new ProductPrice();
        p.setProductPriceAmount(new BigDecimal(amount));
        p.setDefaultPrice(isDefault);
        return p;
    }

    private Product productWith(ProductPrice... prices) {
        Set<ProductPrice> set = new HashSet<>();
        for (ProductPrice p : prices) { set.add(p); }
        ProductAvailability a = new ProductAvailability();
        a.setPrices(set);
        Set<ProductAvailability> avs = new HashSet<>();
        avs.add(a);
        Product product = new Product();
        product.setAvailabilities(avs);
        return product;
    }

    @Test
    @DisplayName("getPrice: no availabilities -> 0 (loop body never runs)")
    void getPrice_noAvailabilities() {
        Product product = new Product();
        product.setAvailabilities(new HashSet<>());
        assertEquals(0, BigDecimal.ZERO.compareTo(utils.getPrice(null, product, Locale.US)));
    }

    @Test
    @DisplayName("getPrice: default price is returned")
    void getPrice_defaultPrice() {
        Product product = productWith(price("25.00", true));
        assertEquals(0, new BigDecimal("25.00").compareTo(utils.getPrice(null, product, Locale.US)));
    }

    @Test
    @DisplayName("getPrice: only a non-default price -> 0 (isDefaultPrice false branch)")
    void getPrice_nonDefaultIgnored() {
        Product product = productWith(price("25.00", false));
        assertEquals(0, BigDecimal.ZERO.compareTo(utils.getPrice(null, product, Locale.US)));
    }

    @Test
    @DisplayName("getPrice: default is picked out of several prices")
    void getPrice_defaultAmongMany() {
        Product product = productWith(price("99.00", false), price("40.00", true));
        assertEquals(0, new BigDecimal("40.00").compareTo(utils.getPrice(null, product, Locale.US)));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: getPrice with null availabilities -> NullPointerException")
    void getPrice_nullAvailabilities() {
        Product product = new Product();
        product.setAvailabilities(null);
        assertThrows(NullPointerException.class, () -> utils.getPrice(null, product, Locale.US));
    }

    @Test
    @DisplayName("getFinalPrice(variant): null variant is rejected")
    void variant_null() {
        assertThrows(NullPointerException.class, () -> utils.getFinalPrice((ProductVariant) null));
    }

    @Test
    @DisplayName("getFinalPrice(variant): variant without a product is rejected")
    void variant_noProduct() {
        assertThrows(NullPointerException.class, () -> utils.getFinalPrice(new ProductVariant()));
    }
}