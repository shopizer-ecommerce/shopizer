package com.salesmanager.test.sqe.unit;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.salesmanager.core.business.constants.Constants;
import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.utils.ProductPriceUtils;
import com.salesmanager.core.model.catalog.product.Product;
import com.salesmanager.core.model.catalog.product.attribute.ProductAttribute;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.catalog.product.price.FinalPrice;
import com.salesmanager.core.model.catalog.product.price.ProductPrice;

class ProductFinalPriceWhiteBoxTest {

    private ProductPriceUtils utils;

    @BeforeEach
    void setUp() { utils = new ProductPriceUtils(); }

    private ProductPrice price(String amount, String special, boolean isDefault) {
        ProductPrice p = new ProductPrice();
        p.setProductPriceAmount(new BigDecimal(amount));
        if (special != null) { p.setProductPriceSpecialAmount(new BigDecimal(special)); }
        p.setDefaultPrice(isDefault);
        return p;
    }

    private Product product(String region, ProductPrice... prices) {
        Set<ProductPrice> set = new HashSet<>();
        for (ProductPrice p : prices) { set.add(p); }
        ProductAvailability a = new ProductAvailability();
        a.setRegion(region);
        a.setPrices(set);
        Set<ProductAvailability> avs = new HashSet<>();
        avs.add(a);
        Product product = new Product();
        product.setAvailabilities(avs);
        return product;
    }

    private Product basic() { return product(Constants.ALL_REGIONS, price("100", null, true)); }

    private ProductAttribute attr(String amount, boolean isDefault) {
        ProductAttribute a = new ProductAttribute();
        if (amount != null) { a.setProductAttributePrice(new BigDecimal(amount)); }
        a.setAttributeDefault(isDefault);
        return a;
    }

    private void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    // ---------- getFinalPrice(Product) ----------
    @Test
    @DisplayName("getFinalPrice(Product): no attributes -> base price and formatted string")
    void product_noAttributes() throws Exception {
        FinalPrice fp = utils.getFinalPrice(basic());
        assertAmount("100", fp.getFinalPrice());
        assertEquals("100.00", fp.getStringPrice());
        assertFalse(fp.isDiscounted());
    }

    @Test
    @DisplayName("getFinalPrice(Product): default attribute price is added to final and original price")
    void product_defaultAttribute() throws Exception {
        Product p = basic();
        p.getAttributes().add(attr("5", true));
        FinalPrice fp = utils.getFinalPrice(p);
        assertAmount("105", fp.getFinalPrice());
        assertAmount("105", fp.getOriginalPrice());
        assertEquals("105.00", fp.getStringPrice());
    }

    @Test
    @DisplayName("getFinalPrice(Product): non-default attribute is ignored")
    void product_nonDefaultAttributeIgnored() throws Exception {
        Product p = basic();
        p.getAttributes().add(attr("5", false));
        assertAmount("100", utils.getFinalPrice(p).getFinalPrice());
    }

    @Test
    @DisplayName("getFinalPrice(Product): default attributes with null or zero price are ignored")
    void product_nullAndZeroAttributePriceIgnored() throws Exception {
        Product p = basic();
        p.getAttributes().add(attr(null, true));
        p.getAttributes().add(attr("0", true));
        assertAmount("100", utils.getFinalPrice(p).getFinalPrice());
    }

    @Test
    @DisplayName("getFinalPrice(Product): several default attributes are summed (5 + 2.5)")
    void product_attributesSummed() throws Exception {
        Product p = basic();
        p.getAttributes().add(attr("5", true));
        p.getAttributes().add(attr("2.5", true));
        assertAmount("107.5", utils.getFinalPrice(p).getFinalPrice());
    }

    @Test
    @DisplayName("getFinalPrice(Product): no availabilities -> ServiceException")
    void product_noAvailabilities() {
        Product p = new Product();
        p.setAvailabilities(new HashSet<>());
        assertThrows(ServiceException.class, () -> utils.getFinalPrice(p));
    }

    @Test
    @DisplayName("getFinalPrice(Product): availability without prices -> ServiceException")
    void product_availabilityWithoutPrices() {
        Product p = product(Constants.ALL_REGIONS);
        assertThrows(ServiceException.class, () -> utils.getFinalPrice(p));
    }

    @Test
    @DisplayName("getFinalPrice(Product): availability with a region other than ALL_REGIONS is not priced")
    void product_wrongRegion() {
        Product p = product("XX-NOT-ALL", price("100", null, true));
        assertThrows(ServiceException.class, () -> utils.getFinalPrice(p));
    }

    @Test
    @DisplayName("getFinalPrice(Product): availability with empty region is not priced")
    void product_emptyRegion() {
        Product p = product("", price("100", null, true));
        assertThrows(ServiceException.class, () -> utils.getFinalPrice(p));
    }

    @Test
    @DisplayName("getFinalPrice(Product): only a non-default price -> first other price is used")
    void product_nonDefaultPriceFallback() throws Exception {
        Product p = product(Constants.ALL_REGIONS, price("100", null, false));
        assertAmount("100", utils.getFinalPrice(p).getFinalPrice());
    }

    // ---------- getFinalPrice(Product, attributes) ----------
    @Test
    @DisplayName("getFinalPrice(Product, null attributes) -> base price")
    void attrs_null() throws Exception {
        assertAmount("100", utils.getFinalPrice(basic(), null).getFinalPrice());
    }

    @Test
    @DisplayName("getFinalPrice(Product, empty list) -> base price")
    void attrs_empty() throws Exception {
        assertAmount("100", utils.getFinalPrice(basic(), new ArrayList<ProductAttribute>()).getFinalPrice());
    }

    @Test
    @DisplayName("getFinalPrice(Product, attributes): prices are summed regardless of the default flag")
    void attrs_summed() throws Exception {
        List<ProductAttribute> list = new ArrayList<>();
        list.add(attr("5", false));
        list.add(attr("3", true));
        FinalPrice fp = utils.getFinalPrice(basic(), list);
        assertAmount("108", fp.getFinalPrice());
        assertAmount("108", fp.getOriginalPrice());
    }

    @Test
    @DisplayName("getFinalPrice(Product, attributes): null, zero and negative attribute prices are ignored")
    void attrs_nonPositiveIgnored() throws Exception {
        List<ProductAttribute> list = new ArrayList<>();
        list.add(attr(null, true));
        list.add(attr("0", true));
        list.add(attr("-4", true));
        assertAmount("100", utils.getFinalPrice(basic(), list).getFinalPrice());
    }

    @Test
    @DisplayName("FAULT EVIDENCE: attributes overload leaves stringPrice unset (Product overload sets it)")
    void attrs_stringPriceNotSet() throws Exception {
        assertNull(utils.getFinalPrice(basic(), null).getStringPrice());
        assertEquals("100.00", utils.getFinalPrice(basic()).getStringPrice());
    }

    @Test
    @DisplayName("FAULT EVIDENCE: Product overload does not add attribute price to the discounted price")
    void discountedPriceInconsistentBetweenOverloads() throws Exception {
        Product withAttr = product(Constants.ALL_REGIONS, price("100", "75", true));
        withAttr.getAttributes().add(attr("10", true));
        FinalPrice a = utils.getFinalPrice(withAttr);
        assertAmount("85", a.getFinalPrice());
        assertAmount("75", a.getDiscountedPrice());   // stale: should be 85

        Product plain = product(Constants.ALL_REGIONS, price("100", "75", true));
        List<ProductAttribute> list = new ArrayList<>();
        list.add(attr("10", true));
        FinalPrice b = utils.getFinalPrice(plain, list);
        assertAmount("85", b.getFinalPrice());
        assertAmount("85", b.getDiscountedPrice());
    }
}