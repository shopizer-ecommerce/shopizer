package com.salesmanager.test.order;
import javax.persistence.EntityManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertTrue;
import org.junit.After;
import com.salesmanager.core.model.catalog.product.variant.ProductVariant;
import org.springframework.test.context.TestPropertySource;
import com.salesmanager.core.model.catalog.product.Product;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.merchant.MerchantStore;
import com.salesmanager.core.model.reference.country.Country;
import com.salesmanager.core.model.reference.currency.Currency;
import com.salesmanager.core.model.reference.language.Language;
import com.salesmanager.core.business.repositories.catalog.product.availability.ProductAvailabilityRepository;

@RunWith(SpringRunner.class)
@SpringBootTest(
    classes = InventoryDatabaseConcurrencyTest.TestConfig.class
)
@TestPropertySource(properties = {
	    "spring.datasource.url=jdbc:h2:mem:inventory-test;DB_CLOSE_DELAY=-1;INIT=CREATE SCHEMA IF NOT EXISTS SALESMANAGER",
	    "spring.datasource.driver-class-name=org.h2.Driver",
	    "spring.datasource.username=sa",
	    "spring.datasource.password=",
	    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
	    "spring.jpa.properties.hibernate.default_schema=SALESMANAGER",
	    "spring.jpa.hibernate.ddl-auto=create-drop"
	})
public class ProductAvailabilityRepositoryTest {
	@Autowired
	private ProductAvailabilityRepository availabilityRepository;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private TransactionTemplate transactionTemplate;

	@Before
	public void setUp() {
	    transactionTemplate = new TransactionTemplate(transactionManager);
	}
	
	@Test
	public void shouldFindProductLevelAvailabilityWithoutVariant() {

	    transactionTemplate.execute(status -> {

	        // Arrange: create a valid merchant store.
	        Country country = new Country("IN");
	        entityManager.persist(country);

	        Language language = new Language("en");
	        entityManager.persist(language);

	        Currency currency = new Currency();
	        currency.setCurrency(java.util.Currency.getInstance("INR"));
	        currency.setName("Indian Rupee");
	        entityManager.persist(currency);

	        MerchantStore store = new MerchantStore();
	        store.setStorename("Repository Test Store");
	        store.setCode("REPOSITORY_TEST");
	        store.setStorephone("9876543210");
	        store.setStorecity("Kochi");
	        store.setStorepostalcode("682001");
	        store.setStoreEmailAddress("repository@example.com");
	        store.setCountry(country);
	        store.setDefaultLanguage(language);
	        store.setLanguages(Collections.singletonList(language));
	        store.setCurrency(currency);

	        entityManager.persist(store);

	        Product product = new Product();
	        product.setSku("REPOSITORY_PRODUCT");
	        product.setMerchantStore(store);

	        entityManager.persist(product);

	        ProductAvailability availability =
	                new ProductAvailability(product, store);

	        availability.setProductQuantity(10);
	        availability.setRegion("ALL");

	        entityManager.persist(availability);

	        entityManager.flush();

	        // Act: search without a variant.
	        List<ProductAvailability> results =
	                availabilityRepository.findMatchingAvailability(
	                        product.getId(),
	                        null,
	                        store.getId(),
	                        "ALL"
	                );

	        // Assert.
	        assertEquals(1, results.size());

	        ProductAvailability found = results.get(0);

	        assertEquals(availability.getId(), found.getId());
	        assertNull(found.getProductVariant());
	        assertEquals(Integer.valueOf(10), found.getProductQuantity());

	        return null;
	    });
	}
	@After
	public void tearDown() {
	    transactionTemplate.execute(status -> {
	        entityManager.createQuery("DELETE FROM ProductAvailability")
	                .executeUpdate();

	        entityManager.createQuery("DELETE FROM ProductVariant")
	                .executeUpdate();

	        entityManager.createQuery("DELETE FROM Product")
	                .executeUpdate();

	        entityManager.createQuery("DELETE FROM MerchantStore")
	                .executeUpdate();

	        entityManager.createQuery("DELETE FROM Country")
	                .executeUpdate();

	        entityManager.createQuery("DELETE FROM Language")
	                .executeUpdate();

	        entityManager.createQuery("DELETE FROM Currency")
	                .executeUpdate();

	        return null;
	    });
	}
	@Test
	public void shouldFindAvailabilityForSpecificProductVariant() {

	    transactionTemplate.execute(status -> {

	        // Arrange: create reference data.
	        Country country = new Country("IN");
	        entityManager.persist(country);

	        Language language = new Language("en");
	        entityManager.persist(language);

	        Currency currency = new Currency();
	        currency.setCurrency(java.util.Currency.getInstance("INR"));
	        currency.setName("Indian Rupee");
	        entityManager.persist(currency);

	        MerchantStore store = new MerchantStore();
	        store.setStorename("Variant Test Store");
	        store.setCode("VARIANT_TEST");
	        store.setStorephone("9876543210");
	        store.setStorecity("Kochi");
	        store.setStorepostalcode("682001");
	        store.setStoreEmailAddress("variant@example.com");
	        store.setCountry(country);
	        store.setDefaultLanguage(language);
	        store.setLanguages(Collections.singletonList(language));
	        store.setCurrency(currency);
	        entityManager.persist(store);

	        // Create parent product.
	        Product product = new Product();
	        product.setSku("VARIANT_PRODUCT");
	        product.setMerchantStore(store);
	        entityManager.persist(product);

	        // Create two variants.
	        ProductVariant small = new ProductVariant();
	        small.setProduct(product);
	        small.setSku("VARIANT_SMALL");
	        entityManager.persist(small);

	        ProductVariant large = new ProductVariant();
	        large.setProduct(product);
	        large.setSku("VARIANT_LARGE");
	        entityManager.persist(large);

	        // Create inventory for Small.
	        ProductAvailability smallAvailability =
	                new ProductAvailability(product, store);

	        smallAvailability.setProductVariant(small);
	        smallAvailability.setProductQuantity(10);
	        smallAvailability.setRegion("ALL");

	        entityManager.persist(smallAvailability);

	        // Create inventory for Large.
	        ProductAvailability largeAvailability =
	                new ProductAvailability(product, store);

	        largeAvailability.setProductVariant(large);
	        largeAvailability.setProductQuantity(5);
	        largeAvailability.setRegion("ALL");

	        entityManager.persist(largeAvailability);

	        entityManager.flush();

	        // Act: request inventory for Large only.
	        List<ProductAvailability> results =
	                availabilityRepository.findMatchingAvailability(
	                        product.getId(),
	                        large.getId(),
	                        store.getId(),
	                        "ALL"
	                );

	        // Assert.
	        assertEquals(1, results.size());

	        ProductAvailability found = results.get(0);

	        assertEquals(
	                largeAvailability.getId(),
	                found.getId()
	        );

	        assertEquals(
	                large.getId(),
	                found.getProductVariant().getId()
	        );

	        assertEquals(
	                Integer.valueOf(5),
	                found.getProductQuantity()
	        );

	        return null;
	    });
	}
	
	@Test
	public void shouldNotReturnInventoryForDifferentMerchant() {

	    transactionTemplate.execute(status -> {

	        // -------------------------------------------------
	        // ARRANGE 1: Create common reference data
	        // -------------------------------------------------

	        Country country = new Country("IN");
	        entityManager.persist(country);

	        Language language = new Language("en");
	        entityManager.persist(language);

	        Currency currency = new Currency();
	        currency.setCurrency(java.util.Currency.getInstance("INR"));
	        currency.setName("Indian Rupee");
	        entityManager.persist(currency);

	        // -------------------------------------------------
	        // ARRANGE 2: Create Merchant A
	        // -------------------------------------------------

	        MerchantStore storeA = new MerchantStore();

	        storeA.setStorename("Merchant A Store");
	        storeA.setCode("MERCHANT_A");
	        storeA.setStorephone("9876543210");
	        storeA.setStorecity("Kochi");
	        storeA.setStorepostalcode("682001");
	        storeA.setStoreEmailAddress("merchantA@example.com");

	        storeA.setCountry(country);
	        storeA.setDefaultLanguage(language);
	        storeA.setLanguages(Collections.singletonList(language));
	        storeA.setCurrency(currency);

	        entityManager.persist(storeA);

	        // -------------------------------------------------
	        // ARRANGE 3: Create Merchant B
	        // -------------------------------------------------

	        MerchantStore storeB = new MerchantStore();

	        storeB.setStorename("Merchant B Store");
	        storeB.setCode("MERCHANT_B");
	        storeB.setStorephone("9876543211");
	        storeB.setStorecity("Kochi");
	        storeB.setStorepostalcode("682002");
	        storeB.setStoreEmailAddress("merchantB@example.com");

	        storeB.setCountry(country);
	        storeB.setDefaultLanguage(language);
	        storeB.setLanguages(Collections.singletonList(language));
	        storeB.setCurrency(currency);

	        entityManager.persist(storeB);

	        // -------------------------------------------------
	        // ARRANGE 4: Create Product owned by Merchant B
	        // -------------------------------------------------

	        Product productB = new Product();

	        productB.setSku("MERCHANT_B_PRODUCT");
	        productB.setMerchantStore(storeB);

	        entityManager.persist(productB);

	        // -------------------------------------------------
	        // ARRANGE 5: Create inventory belonging to Merchant B
	        // -------------------------------------------------

	        ProductAvailability availabilityB =
	                new ProductAvailability(productB, storeB);

	        availabilityB.setProductQuantity(20);
	        availabilityB.setRegion("ALL");

	        entityManager.persist(availabilityB);

	        entityManager.flush();

	        // -------------------------------------------------
	        // ACT: Merchant A tries to retrieve Merchant B's inventory
	        // -------------------------------------------------

	        List<ProductAvailability> results =
	                availabilityRepository.findMatchingAvailability(
	                        productB.getId(),
	                        null,
	                        storeA.getId(),
	                        "ALL"
	                );

	        // -------------------------------------------------
	        // ASSERT: Merchant A must not access Merchant B's inventory
	        // -------------------------------------------------

	        assertTrue(
	                "Merchant A must not access Merchant B's inventory",
	                results.isEmpty()
	        );

	        return null;
	    });
	}
}
