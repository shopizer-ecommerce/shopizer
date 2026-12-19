package com.salesmanager.test.sqe.integration;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.salesmanager.shop.model.catalog.product.ReadableProduct;
import com.salesmanager.shop.model.shoppingcart.PersistableShoppingCartItem;
import com.salesmanager.shop.model.shoppingcart.ReadableShoppingCart;
import com.salesmanager.test.shop.common.ServicesTestSupport;

public class CartWorkflowIntegrationTest extends ServicesTestSupport {

    private PersistableShoppingCartItem item(ReadableProduct p, int qty) {
        PersistableShoppingCartItem i = new PersistableShoppingCartItem();
        i.setProduct(p.getSku());
        i.setQuantity(qty);
        return i;
    }

    private ReadableShoppingCart createCart(ReadableProduct p, int qty) {
        ResponseEntity<ReadableShoppingCart> r = testRestTemplate.postForEntity("/api/v1/cart/",
                new HttpEntity<>(item(p, qty), getHeader()), ReadableShoppingCart.class);
        assertEquals(HttpStatus.CREATED, r.getStatusCode());
        return r.getBody();
    }

    private ReadableShoppingCart getCart(String code) {
        ResponseEntity<ReadableShoppingCart> r = testRestTemplate.exchange("/api/v1/cart/" + code,
                HttpMethod.GET, new HttpEntity<>(getHeader()), ReadableShoppingCart.class);
        assertEquals(HttpStatus.OK, r.getStatusCode());
        return r.getBody();
    }

    @Test
    @DisplayName("Product module -> Cart module: new cart holds the product and is persisted with qty 1")
    void productToCart_createsPersistedCart() {
        ReadableProduct p = sampleProduct("sqe-flow-a");
        ReadableShoppingCart cart = createCart(p, 1);
        assertEquals(1, cart.getQuantity());
        assertNotNull(cart.getCode());
        assertEquals(cart.getCode(), getCart(cart.getCode()).getCode());
        assertEquals(1, getCart(cart.getCode()).getQuantity());
    }

    @Test
    @DisplayName("Add second product to existing cart: quantity becomes 2 and is persisted")
    void addSecondProduct_updatesCart() {
        ReadableProduct p1 = sampleProduct("sqe-flow-b1");
        ReadableProduct p2 = sampleProduct("sqe-flow-b2");
        ReadableShoppingCart cart = createCart(p1, 1);

        ResponseEntity<ReadableShoppingCart> r = testRestTemplate.exchange("/api/v1/cart/" + cart.getCode(),
                HttpMethod.PUT, new HttpEntity<>(item(p2, 1), getHeader()), ReadableShoppingCart.class);
        assertEquals(HttpStatus.CREATED, r.getStatusCode());
        assertEquals(2, r.getBody().getQuantity());
        assertEquals(2, getCart(cart.getCode()).getQuantity());
    }

    @Test
    @DisplayName("Multi-update sets item quantities (2 + 2 = 4), not adds to them")
    void multiUpdate_setsQuantities() {
        ReadableProduct p1 = sampleProduct("sqe-flow-c1");
        ReadableProduct p2 = sampleProduct("sqe-flow-c2");
        ReadableShoppingCart cart = createCart(p1, 1);
        testRestTemplate.exchange("/api/v1/cart/" + cart.getCode(), HttpMethod.PUT,
                new HttpEntity<>(item(p2, 1), getHeader()), ReadableShoppingCart.class);

        PersistableShoppingCartItem[] updates = { item(p1, 2), item(p2, 2) };
        ResponseEntity<ReadableShoppingCart> r = testRestTemplate.exchange("/api/v1/cart/" + cart.getCode() + "/multi",
                HttpMethod.POST, new HttpEntity<>(updates, getHeader()), ReadableShoppingCart.class);
        assertEquals(HttpStatus.CREATED, r.getStatusCode());
        assertEquals(4, r.getBody().getQuantity());
        assertEquals(4, getCart(cart.getCode()).getQuantity());
    }

    @Test
    @DisplayName("Multi-update with quantity 0 removes that item from the persisted cart")
    void multiUpdate_zeroQuantityRemovesItem() {
        ReadableProduct p1 = sampleProduct("sqe-flow-d1");
        ReadableProduct p2 = sampleProduct("sqe-flow-d2");
        ReadableShoppingCart cart = createCart(p1, 1);
        testRestTemplate.exchange("/api/v1/cart/" + cart.getCode(), HttpMethod.PUT,
                new HttpEntity<>(item(p2, 1), getHeader()), ReadableShoppingCart.class);

        PersistableShoppingCartItem[] updates = { item(p1, 0) };
        ResponseEntity<ReadableShoppingCart> r = testRestTemplate.exchange("/api/v1/cart/" + cart.getCode() + "/multi",
                HttpMethod.POST, new HttpEntity<>(updates, getHeader()), ReadableShoppingCart.class);
        assertEquals(HttpStatus.CREATED, r.getStatusCode());
        assertEquals(1, r.getBody().getQuantity());
        assertEquals(1, getCart(cart.getCode()).getQuantity());
    }

    @Test
    @DisplayName("Delete item by SKU with ?body=true returns 200 and the remaining cart")
    void deleteItem_returnsRemainingCart() {
        ReadableProduct p1 = sampleProduct("sqe-flow-e1");
        ReadableProduct p2 = sampleProduct("sqe-flow-e2");
        ReadableShoppingCart cart = createCart(p1, 1);
        testRestTemplate.exchange("/api/v1/cart/" + cart.getCode(), HttpMethod.PUT,
                new HttpEntity<>(item(p2, 1), getHeader()), ReadableShoppingCart.class);

        ResponseEntity<ReadableShoppingCart> r = testRestTemplate.exchange(
                "/api/v1/cart/" + cart.getCode() + "/product/" + p2.getSku() + "?body=true",
                HttpMethod.DELETE, null, ReadableShoppingCart.class);
        assertEquals(HttpStatus.OK, r.getStatusCode());
        assertEquals(1, getCart(cart.getCode()).getQuantity());
    }

    @Test
    @DisplayName("Adding to a cart code that does not exist returns 404")
    void unknownCart_returns404() {
        ReadableProduct p = sampleProduct("sqe-flow-f");
        ResponseEntity<ReadableShoppingCart> r = testRestTemplate.exchange("/api/v1/cart/does-not-existbreakIt",
                HttpMethod.PUT, new HttpEntity<>(item(p, 1), getHeader()), ReadableShoppingCart.class);
        assertEquals(HttpStatus.NOT_FOUND, r.getStatusCode());
    }
}