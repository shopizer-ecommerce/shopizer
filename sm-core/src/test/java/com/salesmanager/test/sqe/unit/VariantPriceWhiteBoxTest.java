package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.salesmanager.core.business.constants.Constants;
import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.utils.ProductPriceUtils;
import com.salesmanager.core.model.catalog.product.Product;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.catalog.product.price.FinalPrice;
import com.salesmanager.core.model.catalog.product.price.ProductPrice;
import com.salesmanager.core.model.catalog.product.variant.ProductVariant;

class VariantPriceWhiteBoxTest {

    private ProductPriceUtils utils;

    @BeforeEach
    void setUp() { utils = new ProductPriceUtils(); }

    private Set<ProductAvailability> availabilityWith(String amount, boolean isDefault) {
        ProductPrice p = new ProductPrice();
        p.setProductPriceAmount(new BigDecimal(amount));
        p.setDefaultPrice(isDefault);
        Set<ProductPrice> prices = new HashSet<>();
        prices.add(p);
        ProductAvailability a = new ProductAvailability();
        a.setRegion(Constants.ALL_REGIONS);
        a.setPrices(prices);
        Set<ProductAvailability> avs = new HashSet<>();
        avs.add(a);
        return avs;
    }

    private Product productWithOwnPrice(String amount) {
        Product product = new Product();
        product.setAvailabilities(availabilityWith(amount, true));
        return product;
    }

    private void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    // ---------- price taken from the default variant (calculateFinalPrice(Product)) ----------
    @Test
    @DisplayName("Product price uses the default-selection variant's availability (50), not the product's (100)")
    void defaultVariantWins() throws Exception {
        Product product = productWithOwnPrice("100");
        ProductVariant v = new ProductVariant();
        v.setDefaultSelection(true);
        v.setAvailabilities(availabilityWith("50", true));
        product.getVariants().add(v);
        assertAmount("50", utils.getFinalPrice(product).getFinalPrice());
    }

    @Test
    @DisplayName("Variants but none default: product's own availability is used")
    void nonDefaultVariantIgnored() throws Exception {
        Product product = productWithOwnPrice("100");
        ProductVariant v = new ProductVariant();
        v.setDefaultSelection(false);
        v.setAvailabilities(availabilityWith("50", true));
        product.getVariants().add(v);
        assertAmount("100", utils.getFinalPrice(product).getFinalPrice());
    }

    @Test
    @DisplayName("FAULT EVIDENCE: default variant without availabilities throws instead of falling back to the product price")
    void defaultVariantWithoutAvailabilities_noFallback() {
        Product product = productWithOwnPrice("100");
        ProductVariant v = new ProductVariant();
        v.setDefaultSelection(true);
        v.setAvailabilities(new HashSet<>());
        product.getVariants().add(v);
        assertThrows(ServiceException.class, () -> utils.getFinalPrice(product));
    }

    // ---------- getFinalPrice(ProductVariant) ----------
    @Test
    @DisplayName("getFinalPrice(variant): default price of the variant is returned")
    void variantOverload_success() throws Exception {
        ProductVariant v = new ProductVariant();
        v.setProduct(new Product());
        v.setAvailabilities(availabilityWith("60", true));
        FinalPrice fp = utils.getFinalPrice(v);
        assertAmount("60", fp.getFinalPrice());
    }

    @Test
    @DisplayName("getFinalPrice(variant): only a non-default price -> that price is used")
    void variantOverload_nonDefaultFallback() throws Exception {
        ProductVariant v = new ProductVariant();
        v.setProduct(new Product());
        v.setAvailabilities(availabilityWith("60", false));
        assertAmount("60", utils.getFinalPrice(v).getFinalPrice());
    }

    @Test
    @DisplayName("getFinalPrice(variant): no availabilities -> ServiceException (no inventory)")
    void variantOverload_noInventory() {
        ProductVariant v = new ProductVariant();
        v.setProduct(new Product());
        v.setAvailabilities(new HashSet<>());
        assertThrows(ServiceException.class, () -> utils.getFinalPrice(v));
    }

    @Test
    @DisplayName("FAULT EVIDENCE: variant overload leaves stringPrice unset")
    void variantOverload_stringPriceNotSet() throws Exception {
        ProductVariant v = new ProductVariant();
        v.setProduct(new Product());
        v.setAvailabilities(availabilityWith("60", true));
        assertNull(utils.getFinalPrice(v).getStringPrice());
    }
}