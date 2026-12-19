package com.salesmanager.test.sqe.integration;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.salesmanager.shop.model.catalog.product.ReadableProduct;
import com.salesmanager.shop.model.shoppingcart.ReadableShoppingCart;
import com.salesmanager.test.shop.common.ServicesTestSupport;

public class CatalogToCartIntegrationTest extends ServicesTestSupport {

    @Test
    @DisplayName("Catalog -> persistence: created product is readable through the v2 API with the same SKU")
    void productCreatedThenReadable() {
        ReadableProduct p = sampleProduct("sqeprod1");
        assertNotNull(p);
        assertEquals("sqeprod1", p.getSku());
    }

    @Test
    @DisplayName("Catalog -> cart: cart created from a product is persisted and readable by its code")
    void cartCreatedThenReadable() {
        ReadableShoppingCart created = sampleCart();
        assertNotNull(created);
        assertNotNull(created.getCode());

        ResponseEntity<ReadableShoppingCart> r = testRestTemplate.exchange(
                "/api/v1/cart/" + created.getCode(), HttpMethod.GET,
                new HttpEntity<>(getHeader()), ReadableShoppingCart.class);

        assertEquals(HttpStatus.OK, r.getStatusCode());
        assertEquals(created.getCode(), r.getBody().getCode());
    }
}