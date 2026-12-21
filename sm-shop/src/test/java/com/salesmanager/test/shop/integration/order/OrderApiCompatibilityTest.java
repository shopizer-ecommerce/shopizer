package com.salesmanager.test.shop.integration.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestHeader;

import com.salesmanager.core.model.customer.Customer;
import com.salesmanager.core.model.merchant.MerchantStore;
import com.salesmanager.core.model.reference.language.Language;
import com.salesmanager.shop.model.order.ShopOrder;
import com.salesmanager.shop.store.api.v1.order.OrderApi;
import com.salesmanager.shop.store.controller.order.facade.OrderFacade;

class OrderApiCompatibilityTest {

    @Test
    void bothCheckoutRoutesMakeIdempotencyHeaderOptional() {
        int checkoutMethods = 0;
        for (Method method : OrderApi.class.getDeclaredMethods()) {
            if (!method.getName().equals("checkout")) {
                continue;
            }

            boolean foundHeader = false;
            for (Annotation[] parameterAnnotations : method.getParameterAnnotations()) {
                for (Annotation annotation : parameterAnnotations) {
                    if (annotation instanceof RequestHeader) {
                        RequestHeader header = (RequestHeader) annotation;
                        if (header.value().equals("Idempotency-Key")) {
                            assertEquals(false, header.required());
                            foundHeader = true;
                        }
                    }
                }
            }
            assertEquals(true, foundHeader);
            checkoutMethods++;
        }
        assertEquals(2, checkoutMethods);
    }

    @Test
    void legacyFourArgumentFacadeMethodRemainsAvailable() throws Exception {
        assertNotNull(OrderFacade.class.getMethod(
                "processOrder",
                ShopOrder.class,
                Customer.class,
                MerchantStore.class,
                Language.class));
    }
}
