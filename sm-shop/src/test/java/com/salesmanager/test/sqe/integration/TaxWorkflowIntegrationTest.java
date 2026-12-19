package com.salesmanager.test.sqe.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import com.salesmanager.shop.model.entity.Entity;
import com.salesmanager.shop.model.entity.EntityExists;
import com.salesmanager.shop.model.tax.PersistableTaxClass;
import com.salesmanager.shop.model.tax.PersistableTaxRate;
import com.salesmanager.shop.model.tax.TaxRateDescription;
import com.salesmanager.test.shop.common.ServicesTestSupport;

public class TaxWorkflowIntegrationTest extends ServicesTestSupport {

    private String uniqueSuffix() { return String.valueOf(System.nanoTime() % 100000); }

    private Entity createTaxClass(String code) {
        PersistableTaxClass tc = new PersistableTaxClass();
        tc.setCode(code);
        tc.setName("SQE class " + code);
        ResponseEntity<Entity> r = testRestTemplate.postForEntity("/api/v1/private/tax/class/",
                new HttpEntity<>(tc, getHeader()), Entity.class);
        assertNotNull(r.getBody());
        assertNotNull(r.getBody().getId());
        assertTrue(r.getBody().getId() > 0);
        return r.getBody();
    }

    private boolean exists(String path, String code) {
        ResponseEntity<EntityExists> r = testRestTemplate.exchange(path + "?code=" + code, HttpMethod.GET,
                new HttpEntity<>(getHeader()), EntityExists.class);
        return r.getBody().isExists();
    }

    @Test
    @DisplayName("Tax class created through the API is found by the unique-code check; an unknown code is not")
    void taxClass_createdThenVisible() {
        String code = "C" + uniqueSuffix();
        createTaxClass(code);
        assertTrue(exists("/api/v1/private/tax/class/unique", code));
        assertFalse(exists("/api/v1/private/tax/class/unique", "NOPE" + code));
    }

    @Test
    @DisplayName("Tax class -> tax rate: a rate that references a newly created class is persisted and visible")
    void taxClassToTaxRate_workflow() {
        String suffix = uniqueSuffix();
        String classCode = "K" + suffix;
        String rateCode = "r" + suffix;
        createTaxClass(classCode);

        PersistableTaxRate rate = new PersistableTaxRate();
        rate.setCode(rateCode);
        rate.setCountry("US");
        rate.setPriority(0);
        rate.setRate(new BigDecimal(5));
        rate.setStore("DEFAULT");
        rate.setTaxClass(classCode);
        rate.setZone("NY");

        TaxRateDescription en = new TaxRateDescription();
        en.setLanguage("en");
        en.setName("SQE rate " + rateCode);
        en.setDescription("SQE integration rate");
        rate.getDescriptions().add(en);

        ResponseEntity<Entity> created = testRestTemplate.postForEntity("/api/v1/private/tax/rate/",
                new HttpEntity<>(rate, getHeader()), Entity.class);
        assertNotNull(created.getBody());
        assertTrue(created.getBody().getId() > 0);

        assertTrue(exists("/api/v1/private/tax/rate/unique", rateCode));
        assertFalse(exists("/api/v1/private/tax/rate/unique", "nope" + rateCode));
    }

    @Test
    @DisplayName("Security layer: private tax API rejects a request without a token")
    void privateApi_requiresAuthentication() {
        ResponseEntity<String> r = testRestTemplate.getForEntity("/api/v1/private/tax/class/unique?code=X", String.class);
        assertTrue(r.getStatusCode().is4xxClientError());
    }
}