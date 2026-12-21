
package com.salesmanager.test.order;

import static org.junit.Assert.assertEquals;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.assertNotEquals;
import org.springframework.transaction.TransactionDefinition;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttemptStatus;
import com.salesmanager.core.business.repositories.inventory.checkout.CheckoutAttemptRepository;
import org.springframework.context.annotation.Import;

import com.salesmanager.core.business.services.inventory.reservation.ReservationService;
import com.salesmanager.core.business.services.inventory.reservation.ReservationServiceImpl;
import com.salesmanager.core.business.services.inventory.checkout.CheckoutAttemptService;
import com.salesmanager.core.business.services.inventory.checkout.CheckoutAttemptServiceImpl;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.persistence.EntityManager;
import javax.persistence.LockModeType;
import javax.persistence.NoResultException;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import com.salesmanager.core.business.repositories.catalog.product.availability.ProductAvailabilityRepository;
import com.salesmanager.core.model.catalog.product.Product;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.inventory.reservation.InventoryReservation;
import com.salesmanager.core.model.inventory.reservation.ReservationStatus;
import com.salesmanager.core.model.merchant.MerchantStore;
import com.salesmanager.core.model.reference.country.Country;
import com.salesmanager.core.model.reference.currency.Currency;
import com.salesmanager.core.model.reference.language.Language;
import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.repositories.inventory.reservation.InventoryReservationRepository;
@RunWith(SpringRunner.class)
@SpringBootTest(classes = InventoryDatabaseConcurrencyTest.TestConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:inventory-test;DB_CLOSE_DELAY=-1;INIT=CREATE SCHEMA IF NOT EXISTS SALESMANAGER",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
public class InventoryDatabaseConcurrencyTest {

    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.salesmanager.core.model")
    @EnableJpaRepositories(basePackageClasses = {
            ProductAvailabilityRepository.class,
            InventoryReservationRepository.class,
            CheckoutAttemptRepository.class
    })
    @Import({ReservationServiceImpl.class, CheckoutAttemptServiceImpl.class})
    static class TestConfig {
    }
    
    @Autowired
    private CheckoutAttemptRepository checkoutAttemptRepository;
    
    @Autowired
    private ReservationService reservationService;

    @Autowired
    private CheckoutAttemptService checkoutAttemptService;
    
    @Autowired
    private InventoryReservationRepository inventoryReservationRepository;
    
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

    /**
     * Test 1:
     * Verify that the Spring JPA context starts
     * and the inventory repository is available.
     */
    @Test
    public void shouldStartJpaContextAndLoadInventoryRepository() {
        assertNotNull(availabilityRepository);
        assertNotNull(inventoryReservationRepository);
        assertNotNull(reservationService);
        assertNotNull(checkoutAttemptRepository);
    }

    /**
     * Test 2:
     * Verify that ProductAvailability can be persisted
     * and reloaded from the H2 database.
     */
    @Test
    @Transactional
    public void shouldPersistAndReloadProductAvailability() {

        Country country = getOrCreateCountry();
        Language language = getOrCreateLanguage();
        Currency currency = getOrCreateCurrency();

        MerchantStore store = getOrCreateMerchantStore(
                "TEST_STORE",
                "Test Store",
                "test@example.com",
                country,
                currency,
                language
        );

        Product product = getOrCreateProduct(
                "TEST_PRODUCT_001",
                store
        );

        ProductAvailability availability =
                getOrCreateAvailability(product, store, 10);

        entityManager.flush();

        Long availabilityId = availability.getId();

        entityManager.clear();

        ProductAvailability reloaded =
                entityManager.find(
                        ProductAvailability.class,
                        availabilityId
                );

        assertNotNull(reloaded);

        assertEquals(
                Integer.valueOf(10),
                reloaded.getProductQuantity()
        );
    }

    /**
     * Test 3:
     * Verify that the inventory repository declares
     * a PESSIMISTIC_WRITE lock.
     */
    @Test
    public void shouldExposePessimisticWriteLockForInventoryLookup()
            throws Exception {

        Method method = ProductAvailabilityRepository.class
                .getMethod("findByIdForUpdate", Long.class);

        Lock lock = method.getAnnotation(Lock.class);

        assertNotNull(
                "Inventory lookup must declare a database lock",
                lock
        );

        assertTrue(
                "Inventory lookup must use PESSIMISTIC_WRITE",
                lock.value() == LockModeType.PESSIMISTIC_WRITE
        );
    }

    /**
     * Helper:
     * Create and commit inventory data so that
     * independent transactions can access the same row.
     */
    private Long createCommittedInventoryFixture() {

        return transactionTemplate.execute(status -> {

            Country country = getOrCreateCountry();
            Language language = getOrCreateLanguage();
            Currency currency = getOrCreateCurrency();

            MerchantStore store = getOrCreateMerchantStore(
                    "CONCURRENCY_STORE",
                    "Concurrency Test Store",
                    "concurrency@example.com",
                    country,
                    currency,
                    language
            );

            Product product = getOrCreateProduct(
                    "CONCURRENCY_PRODUCT",
                    store
            );

            ProductAvailability availability =
                    getOrCreateAvailability(product, store, 10);

            entityManager.flush();

            return availability.getId();
        });
    }

    /**
     * Test 4:
     * Verify that a second transaction cannot acquire
     * the same inventory write lock while the first
     * transaction is holding it.
     */
    @Test
    public void shouldBlockSecondTransactionUntilFirstReleasesInventoryLock()
            throws Exception {

    	Long availabilityId = createCommittedInventoryFixture();
        CountDownLatch firstLockAcquired = new CountDownLatch(1);
        CountDownLatch secondAttemptingLock = new CountDownLatch(1);
        CountDownLatch releaseFirstLock = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {

            // Transaction A acquires the inventory lock.
            Future<?> firstTransaction = executor.submit(() -> {

                transactionTemplate.execute(status -> {

                    ProductAvailability availability =
                            availabilityRepository.findByIdForUpdate(
                                    availabilityId
                            );

                    assertNotNull(availability);

                    firstLockAcquired.countDown();

                    try {
                        if (!releaseFirstLock.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Timed out waiting to release inventory lock"
                            );
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }

                    return null;
                });
            });

            // Ensure Transaction A has acquired the lock.
            assertTrue(
                    "Transaction A did not acquire the lock",
                    firstLockAcquired.await(5, TimeUnit.SECONDS)
            );

            // Transaction B attempts to acquire the same lock.
            Future<ProductAvailability> secondTransaction =
                    executor.submit(() -> {

                        return transactionTemplate.execute(status -> {

                            secondAttemptingLock.countDown();

                            return availabilityRepository.findByIdForUpdate(
                                    availabilityId
                            );
                        });
                    });

            assertTrue(
                    "Transaction B did not start",
                    secondAttemptingLock.await(5, TimeUnit.SECONDS)
            );

            // Transaction B should still be waiting.
            assertFalse(
                    "Transaction B acquired the lock while A was holding it",
                    secondTransaction.isDone()
            );

            // Allow Transaction A to finish and release its lock.
            releaseFirstLock.countDown();

            // Both transactions should now complete.
            firstTransaction.get(5, TimeUnit.SECONDS);

            ProductAvailability result =
                    secondTransaction.get(5, TimeUnit.SECONDS);

            assertNotNull(
                    "Transaction B should acquire the lock after A releases it",
                    result
            );

        } finally {

            // Prevent a hanging thread if an assertion fails.
            releaseFirstLock.countDown();

            executor.shutdownNow();

            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }
    /**
     * Test:
     * Verify that two concurrent checkout attempts cannot
     * reserve the same final unit of inventory.
     *
     * Initial physical stock = 1
     * Customer A requests = 1
     * Customer B requests = 1
     *
     * Expected:
     * Exactly one reservation succeeds.
     * The other checkout is rejected.
     */
    @Test
    public void shouldPreventOversellingWhenTwoCheckoutsReserveLastUnit()
            throws Exception {

        // -----------------------------------------------------
        // ARRANGE: Create inventory with exactly 1 unit
        // -----------------------------------------------------

        Long availabilityId =
                createCommittedInventoryFixture("OVERSELL");

        // Change physical stock from the fixture's default 10 to 1.
        transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId);

            assertNotNull(availability);

            availability.setProductQuantity(1);

            availabilityRepository.save(availability);

            entityManager.flush();

            return null;
        });

        // Create two independent checkout attempts.
        Long firstAttemptId =
                createCommittedCheckoutAttempt(
                        availabilityId,
                        "OVERSELL_A");

        Long secondAttemptId =
                createCommittedCheckoutAttempt(
                        availabilityId,
                        "OVERSELL_B");

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            // -------------------------------------------------
            // ACT: Both customers attempt to reserve 1 unit
            // -------------------------------------------------

            Future<Boolean> firstCustomer =
                    executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Timed out waiting to start");
                        }

                        CheckoutAttempt attempt = new CheckoutAttempt();
                        attempt.setId(firstAttemptId);

                        try {
                            reservationService.reserve(
                                    attempt,
                                    availabilityId,
                                    1);

                            return true;

                        } catch (ServiceException exception) {

                            return false;
                        }
                    });

            Future<Boolean> secondCustomer =
                    executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Timed out waiting to start");
                        }

                        CheckoutAttempt attempt = new CheckoutAttempt();
                        attempt.setId(secondAttemptId);

                        try {
                            reservationService.reserve(
                                    attempt,
                                    availabilityId,
                                    1);

                            return true;

                        } catch (ServiceException exception) {

                            return false;
                        }
                    });

            // Ensure both threads are ready.
            assertTrue(
                    "Both customers should be ready",
                    ready.await(5, TimeUnit.SECONDS));

            // Release both threads simultaneously.
            start.countDown();

            boolean firstSucceeded =
                    firstCustomer.get(15, TimeUnit.SECONDS);

            boolean secondSucceeded =
                    secondCustomer.get(15, TimeUnit.SECONDS);

            // -------------------------------------------------
            // ASSERT 1: Exactly one customer succeeds
            // -------------------------------------------------

            assertTrue(
                    "Exactly one checkout must reserve the final unit",
                    firstSucceeded ^ secondSucceeded);

            // -------------------------------------------------
            // ASSERT 2: Verify final database state
            // -------------------------------------------------

            transactionTemplate.execute(status -> {

                entityManager.clear();

                ProductAvailability availability =
                        entityManager.find(
                                ProductAvailability.class,
                                availabilityId);

                Long activeReservedQuantity =
                        inventoryReservationRepository
                                .sumActiveReservedQuantity(
                                        availabilityId,
                                        ReservationStatus.ACTIVE,
                                        new Date(),
                                        Collections.emptyList());

                assertNotNull(availability);

                assertEquals(
                        "Physical stock must remain unchanged",
                        Integer.valueOf(1),
                        availability.getProductQuantity());

                assertEquals(
                        "Only one unit must be reserved",
                        Long.valueOf(1),
                        activeReservedQuantity);

                return null;
            });

        } finally {

            start.countDown();

            executor.shutdownNow();

            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }
    
    /**
     * Verify that reserveAll() rolls back every reservation
     * when one inventory item has insufficient stock.
     *
     * Product A: Stock 10, Requested 2
     * Product B: Stock 10, Requested 3
     * Product C: Stock 1,  Requested 2
     *
     * Expected:
     * - Reservation operation fails.
     * - No reservations are persisted.
     * - Physical stock remains unchanged.
     */
    @Test
    public void shouldRollbackAllReservationsWhenOneItemHasInsufficientStock()
            throws Exception {

        // -----------------------------------------------------
        // ARRANGE: Create three products under the same merchant
        // -----------------------------------------------------

        Long[] availabilityIds = transactionTemplate.execute(status -> {

            Country country = getOrCreateCountry();
            Language language = getOrCreateLanguage();
            Currency currency = getOrCreateCurrency();

            MerchantStore store = getOrCreateMerchantStore(
                    "ATOMIC_STORE",
                    "Atomic Test Store",
                    "atomic@example.com",
                    country,
                    currency,
                    language);

            Product productA = getOrCreateProduct("ATOMIC_A", store);
            Product productB = getOrCreateProduct("ATOMIC_B", store);
            Product productC = getOrCreateProduct("ATOMIC_C", store);

            ProductAvailability availabilityA =
                    getOrCreateAvailability(productA, store, 10);

            ProductAvailability availabilityB =
                    getOrCreateAvailability(productB, store, 10);

            ProductAvailability availabilityC =
                    getOrCreateAvailability(productC, store, 1);

            entityManager.flush();

            return new Long[] {
                    availabilityA.getId(),
                    availabilityB.getId(),
                    availabilityC.getId()
            };
        });

        // Create a checkout attempt belonging to the same merchant.
        Long checkoutAttemptId =
                createCommittedCheckoutAttempt(
                        availabilityIds[0],
                        "ATOMIC_ROLLBACK");

        CheckoutAttempt checkoutAttempt = new CheckoutAttempt();
        checkoutAttempt.setId(checkoutAttemptId);

        // -----------------------------------------------------
        // ACT: Request reservations for all three products
        // -----------------------------------------------------

        Map<Long, Integer> requestedItems = new HashMap<>();

        requestedItems.put(availabilityIds[0], 2);
        requestedItems.put(availabilityIds[1], 3);
        requestedItems.put(availabilityIds[2], 2);

        boolean reservationFailed = false;

        try {
            reservationService.reserveAll(
                    checkoutAttempt,
                    requestedItems);

        } catch (ServiceException exception) {
            reservationFailed = true;
        }

        // -----------------------------------------------------
        // ASSERT 1: The operation must fail
        // -----------------------------------------------------

        assertTrue(
                "Bulk reservation should fail because Product C has insufficient stock",
                reservationFailed);

        // -----------------------------------------------------
        // ASSERT 2: No reservations should remain persisted
        // -----------------------------------------------------

        transactionTemplate.execute(status -> {

            entityManager.clear();

            List<InventoryReservation> reservations =
                    inventoryReservationRepository
                            .findByCheckoutAttempt_Id(checkoutAttemptId);

            assertEquals(
                    "All reservations must roll back",
                    0,
                    reservations.size());

            // -------------------------------------------------
            // ASSERT 3: Physical stock must remain unchanged
            // -------------------------------------------------

            Integer[] expectedStock = {10, 10, 1};

            for (int i = 0; i < availabilityIds.length; i++) {

                ProductAvailability availability =
                        entityManager.find(
                                ProductAvailability.class,
                                availabilityIds[i]);

                assertNotNull(availability);

                assertEquals(
                        "Physical stock must remain unchanged",
                        expectedStock[i],
                        availability.getProductQuantity());
            }

            return null;
        });
    }
    /**
     * Test 5:
     * Verify that an InventoryReservation can be persisted
     * and reloaded from the H2 database.
     */
    @Test
    public void shouldPersistAndReloadInventoryReservation() {

    	Long availabilityId =
    	        createCommittedInventoryFixture("PERSIST_RESERVATION");

    	Long checkoutAttemptId =
    	        createCommittedCheckoutAttempt(
    	                availabilityId,
    	                "PERSIST_RESERVATION");

    	Long reservationId = transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            InventoryReservation reservation =
                    new InventoryReservation();

            reservation.setProductAvailability(availability);
            reservation.setQuantity(3);
            reservation.setStatus(ReservationStatus.ACTIVE);

            reservation.setExpiresAt(
                    new Date(System.currentTimeMillis() + 15 * 60 * 1000)
            );

           
            
            CheckoutAttempt checkoutAttempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            checkoutAttemptId);

            reservation.setCheckoutAttempt(checkoutAttempt);
            
            entityManager.persist(reservation);
            entityManager.flush();

            return reservation.getId();
        });

        // Read the reservation in a separate transaction.
        transactionTemplate.execute(status -> {

            InventoryReservation savedReservation =
                    entityManager.find(
                            InventoryReservation.class,
                            reservationId
                    );

            assertNotNull(savedReservation);

            assertEquals(
                    Integer.valueOf(3),
                    savedReservation.getQuantity()
            );

            assertEquals(
                    ReservationStatus.ACTIVE,
                    savedReservation.getStatus()
            );

            assertEquals(
                    checkoutAttemptId,
                    savedReservation.getCheckoutAttempt().getId()
            );

            assertEquals(
                    availabilityId,
                    savedReservation.getProductAvailability().getId()
            );

            return null;
        });
    }
    
    /**
     * Test 7:
     * Verify that an overdue ACTIVE reservation can be
     * identified and its EXPIRED status persisted in H2.
     */
    @Test
    public void shouldPersistExpiredReservationStatus() {

    	Long availabilityId =
    	        createCommittedInventoryFixture("PERSIST_EXPIRATION");

    	Long checkoutAttemptId =
    	        createCommittedCheckoutAttempt(
    	                availabilityId,
    	                "PERSIST_EXPIRATION");

    	Long reservationId = transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            InventoryReservation reservation =
                    new InventoryReservation();

            reservation.setProductAvailability(availability);
            reservation.setQuantity(3);
            reservation.setStatus(ReservationStatus.ACTIVE);

            // Expiry time is in the past.
            reservation.setExpiresAt(
                    new Date(System.currentTimeMillis() - 60_000)
            );

            CheckoutAttempt checkoutAttempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            checkoutAttemptId);

            reservation.setCheckoutAttempt(checkoutAttempt);

            entityManager.persist(reservation);
            entityManager.flush();

            return reservation.getId();
        });

        // Find overdue ACTIVE reservations using the actual repository.
        transactionTemplate.execute(status -> {

            List<InventoryReservation> expiredCandidates =
                    inventoryReservationRepository
                            .findByStatusAndExpiresAtLessThanEqual(
                                    ReservationStatus.ACTIVE,
                                    new Date()
                            );

            InventoryReservation candidate = expiredCandidates.stream()
                    .filter(r -> reservationId.equals(r.getId()))
                    .findFirst()
                    .orElse(null);

            assertNotNull(
                    "Overdue reservation should be returned by repository",
                    candidate
            );

            candidate.setStatus(ReservationStatus.EXPIRED);

            inventoryReservationRepository.save(candidate);

            entityManager.flush();

            return null;
        });

        // Clear persistence context and reload from database.
        transactionTemplate.execute(status -> {

            entityManager.clear();

            InventoryReservation reloaded =
                    entityManager.find(
                            InventoryReservation.class,
                            reservationId
                    );

            assertNotNull(reloaded);

            assertEquals(
                    ReservationStatus.EXPIRED,
                    reloaded.getStatus()
            );

            return null;
        });
    }
    @Test
    
    public void shouldExpireOverdueReservationThroughService() throws Exception {

    	Long availabilityId =
    	        createCommittedInventoryFixture("EXPIRY");

    	Long checkoutAttemptId =
    	        createCommittedCheckoutAttempt(
    	                availabilityId,
    	                "EXPIRY");

        Long reservationId = transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(ProductAvailability.class, availabilityId);

            InventoryReservation reservation = new InventoryReservation();
            reservation.setProductAvailability(availability);
            reservation.setQuantity(2);
            reservation.setStatus(ReservationStatus.ACTIVE);
            CheckoutAttempt checkoutAttempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            checkoutAttemptId);

            reservation.setCheckoutAttempt(checkoutAttempt);
            reservation.setExpiresAt(
                    new Date(System.currentTimeMillis() - 60_000));

            InventoryReservation saved =
                    inventoryReservationRepository.saveAndFlush(reservation);

            return saved.getId();
        });

        int expiredCount = reservationService.expireReservations();

        assertEquals(1, expiredCount);

        InventoryReservation updated = transactionTemplate.execute(status ->
                inventoryReservationRepository.findById(reservationId).orElse(null)
        );

        assertNotNull(updated);
        assertEquals(ReservationStatus.EXPIRED, updated.getStatus());
    }
    
    /**
     * Test:
     * Verify the complete reservation and confirmation lifecycle.
     *
     * 1. Reserve inventory without reducing physical stock.
     * 2. Confirm reservation and reduce physical stock.
     * 3. Confirm again and ensure stock is not deducted twice.
     */
    @Test
    public void shouldReserveAndConfirmInventoryWithoutDoubleDeduction()
            throws Exception {

        // -----------------------------------------------------
        // ARRANGE: Create inventory with physical stock = 10
        // -----------------------------------------------------

    	Long availabilityId =
    	        createCommittedInventoryFixture("LIFECYCLE");

    	Long checkoutAttemptId =
    	        createCommittedCheckoutAttempt(
    	                availabilityId,
    	                "LIFECYCLE");

    	CheckoutAttempt checkoutAttempt = new CheckoutAttempt();
    	checkoutAttempt.setId(checkoutAttemptId);

    	InventoryReservation reservation =
    	        reservationService.reserve(
    	                checkoutAttempt,
    	                availabilityId,
    	                3);

        assertNotNull("Reservation should be created", reservation);
        assertNotNull("Reservation should have an ID", reservation.getId());

        Long reservationId = reservation.getId();

        // -----------------------------------------------------
        // ASSERT 1: Reservation is ACTIVE, stock remains 10
        // -----------------------------------------------------

        transactionTemplate.execute(status -> {

            entityManager.clear();

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            InventoryReservation savedReservation =
                    entityManager.find(
                            InventoryReservation.class,
                            reservationId
                    );

            assertNotNull(availability);
            assertNotNull(savedReservation);

            assertEquals(
                    "Physical stock must not decrease during reservation",
                    Integer.valueOf(10),
                    availability.getProductQuantity()
            );

            assertEquals(
                    ReservationStatus.ACTIVE,
                    savedReservation.getStatus()
            );

            return null;
        });

        // -----------------------------------------------------
        // ACT 2: Confirm reservation
        // -----------------------------------------------------

        InventoryReservation confirmedReservation =
                reservationService.confirm(reservationId);

        assertNotNull(confirmedReservation);

        // -----------------------------------------------------
        // ASSERT 2: Reservation is CONFIRMED, stock becomes 7
        // -----------------------------------------------------

        transactionTemplate.execute(status -> {

            entityManager.clear();

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            InventoryReservation savedReservation =
                    entityManager.find(
                            InventoryReservation.class,
                            reservationId
                    );

            assertNotNull(availability);
            assertNotNull(savedReservation);

            assertEquals(
                    "Physical stock should decrease from 10 to 7",
                    Integer.valueOf(7),
                    availability.getProductQuantity()
            );

            assertEquals(
                    ReservationStatus.CONFIRMED,
                    savedReservation.getStatus()
            );

            return null;
        });

        // -----------------------------------------------------
        // ACT 3: Confirm the same reservation again
        // -----------------------------------------------------

        InventoryReservation duplicateConfirmation =
                reservationService.confirm(reservationId);

        assertNotNull(duplicateConfirmation);

        // -----------------------------------------------------
        // ASSERT 3: Stock must remain 7
        // -----------------------------------------------------

        transactionTemplate.execute(status -> {

            entityManager.clear();

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            InventoryReservation savedReservation =
                    entityManager.find(
                            InventoryReservation.class,
                            reservationId
                    );

            assertNotNull(availability);
            assertNotNull(savedReservation);

            assertEquals(
                    "Duplicate confirmation must not deduct stock again",
                    Integer.valueOf(7),
                    availability.getProductQuantity()
            );

            assertEquals(
                    ReservationStatus.CONFIRMED,
                    savedReservation.getStatus()
            );

            return null;
        });
    }
    
    /**
     * Test:
     * Verify that releasing a reservation frees reserved inventory
     * without changing physical stock.
     *
     * 1. Reserve 3 units.
     * 2. Release the reservation.
     * 3. Verify physical stock remains unchanged.
     * 4. Verify active reserved quantity becomes zero.
     * 5. Release again and verify idempotency.
     */
    @Test
    public void shouldReleaseReservationWithoutChangingPhysicalStock()
            throws Exception {

        // -----------------------------------------------------
        // ARRANGE: Create inventory with physical stock = 10
        // -----------------------------------------------------

        Long availabilityId =
                createCommittedInventoryFixture("RELEASE");

        Long checkoutAttemptId =
                createCommittedCheckoutAttempt(
                        availabilityId,
                        "RELEASE");
        // -----------------------------------------------------
        // ACT 1: Reserve 3 units
        // -----------------------------------------------------

        CheckoutAttempt checkoutAttempt = new CheckoutAttempt();
        checkoutAttempt.setId(checkoutAttemptId);

        InventoryReservation reservation =
                reservationService.reserve(
                        checkoutAttempt,
                        availabilityId,
                        3);

        assertNotNull(reservation);
        assertNotNull(reservation.getId());

        Long reservationId = reservation.getId();

        // -----------------------------------------------------
        // ASSERT 1: Reservation is ACTIVE
        // Physical stock remains 10
        // Active reserved quantity is 3
        // -----------------------------------------------------

        transactionTemplate.execute(status -> {

            entityManager.clear();

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            InventoryReservation savedReservation =
                    entityManager.find(
                            InventoryReservation.class,
                            reservationId
                    );

            Long reservedQuantity =
                    inventoryReservationRepository.sumActiveReservedQuantity(
                            availabilityId,
                            ReservationStatus.ACTIVE,
                            new Date(),
                            Collections.emptyList()
                    );

            assertNotNull(availability);
            assertNotNull(savedReservation);

            assertEquals(
                    Integer.valueOf(10),
                    availability.getProductQuantity()
            );

            assertEquals(
                    ReservationStatus.ACTIVE,
                    savedReservation.getStatus()
            );

            assertEquals(
                    Long.valueOf(3),
                    reservedQuantity
            );

            return null;
        });

        // -----------------------------------------------------
        // ACT 2: Release reservation
        // -----------------------------------------------------

        InventoryReservation releasedReservation =
                reservationService.release(reservationId);

        assertNotNull(releasedReservation);

        // -----------------------------------------------------
        // ASSERT 2: Reservation is RELEASED
        // Physical stock remains 10
        // Active reserved quantity becomes 0
        // -----------------------------------------------------

        transactionTemplate.execute(status -> {

            entityManager.clear();

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            InventoryReservation savedReservation =
                    entityManager.find(
                            InventoryReservation.class,
                            reservationId
                    );

            Long reservedQuantity =
                    inventoryReservationRepository.sumActiveReservedQuantity(
                            availabilityId,
                            ReservationStatus.ACTIVE,
                            new Date(),
                            Collections.emptyList()
                    );

            assertNotNull(availability);
            assertNotNull(savedReservation);

            assertEquals(
                    "Release must not change physical stock",
                    Integer.valueOf(10),
                    availability.getProductQuantity()
            );

            assertEquals(
                    ReservationStatus.RELEASED,
                    savedReservation.getStatus()
            );

            assertEquals(
                    "Released reservation must not count as active reserved stock",
                    Long.valueOf(0),
                    reservedQuantity
            );

            return null;
        });

        // -----------------------------------------------------
        // ACT 3: Release the same reservation again
        // -----------------------------------------------------

        InventoryReservation duplicateRelease =
                reservationService.release(reservationId);

        assertNotNull(duplicateRelease);

        // -----------------------------------------------------
        // ASSERT 3: Duplicate release changes nothing
        // -----------------------------------------------------

        transactionTemplate.execute(status -> {

            entityManager.clear();

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            InventoryReservation savedReservation =
                    entityManager.find(
                            InventoryReservation.class,
                            reservationId
                    );

            assertNotNull(availability);
            assertNotNull(savedReservation);

            assertEquals(
                    "Duplicate release must not change physical stock",
                    Integer.valueOf(10),
                    availability.getProductQuantity()
            );

            assertEquals(
                    ReservationStatus.RELEASED,
                    savedReservation.getStatus()
            );

            return null;
        });
    }
    @Test
    public void shouldInspectInventoryReservationTableColumns() {

        transactionTemplate.execute(status -> {

            List<?> columns = entityManager
                    .createNativeQuery(
                            "SELECT COLUMN_NAME, ORDINAL_POSITION " +
                            "FROM INFORMATION_SCHEMA.COLUMNS " +
                            "WHERE TABLE_NAME = 'INVENTORY_RESERVATION' " +
                            "ORDER BY ORDINAL_POSITION"
                    )
                    .getResultList();

            for (Object column : columns) {
			Object[] columnData = (Object[]) column;
                System.out.println(
                        "COLUMN: " + columnData[0] +
                        " | POSITION: " + columnData[1]
                );
            }

            return null;
        });
    }
    @Test
    public void shouldRollbackStockDeductionWhenConfirmationFails()
            throws Exception {

    	Long availabilityId =
    	        createCommittedInventoryFixture("ROLLBACK");

    	Long checkoutAttemptId =
    	        createCommittedCheckoutAttempt(
    	                availabilityId,
    	                "ROLLBACK");

    	CheckoutAttempt checkoutAttempt = new CheckoutAttempt();
    	checkoutAttempt.setId(checkoutAttemptId);

    	InventoryReservation reservation =
    	        reservationService.reserve(
    	                checkoutAttempt,
    	                availabilityId,
    	                3);
        Long reservationId = reservation.getId();

        // Add a temporary constraint that rejects CONFIRMED
        // for this specific reservation only.
        boolean constraintCreated = false;

        try {
            transactionTemplate.execute(status -> {
                entityManager.createNativeQuery(
                        "ALTER TABLE SALESMANAGER.INVENTORY_RESERVATION " +
                        "ADD CONSTRAINT TEST_REJECT_CONFIRMATION " +
                        "CHECK (RESERVATION_ID <> " + reservationId +
                        " OR STATUS <> 'CONFIRMED')"
                ).executeUpdate();

                return null;
            });

            constraintCreated = true;

            // Act: confirmation should fail when the database
            // rejects the CONFIRMED status update.
            boolean confirmationFailed = false;

            try {
                reservationService.confirm(reservationId);
            } catch (RuntimeException exception) {
                confirmationFailed = true;
            }

            assertTrue(
                    "Confirmation should fail because of the test constraint",
                    confirmationFailed
            );

            // Assert: both database changes must have rolled back.
            transactionTemplate.execute(status -> {

                entityManager.clear();

                ProductAvailability availability =
                        entityManager.find(
                                ProductAvailability.class,
                                availabilityId
                        );

                InventoryReservation savedReservation =
                        entityManager.find(
                                InventoryReservation.class,
                                reservationId
                        );

                assertNotNull(availability);
                assertNotNull(savedReservation);

                assertEquals(
                        "Stock must remain unchanged after rollback",
                        Integer.valueOf(10),
                        availability.getProductQuantity()
                );

                assertEquals(
                        "Reservation must remain ACTIVE after rollback",
                        ReservationStatus.ACTIVE,
                        savedReservation.getStatus()
                );

                return null;
            });

        } finally {

            if (constraintCreated) {
                transactionTemplate.execute(status -> {
                    entityManager.createNativeQuery(
                            "ALTER TABLE SALESMANAGER.INVENTORY_RESERVATION " +
                            "DROP CONSTRAINT TEST_REJECT_CONFIRMATION"
                    ).executeUpdate();

                    return null;
                });
            }
        }
    }
    
    /**
     * Verify that CheckoutAttempt can be persisted
     * and reloaded from the H2 database.
     */
    @Test
    public void shouldPersistAndReloadCheckoutAttempt() {

        // Arrange: create a merchant store using the existing fixture.
        Long availabilityId = createCommittedInventoryFixture("CHECKOUT");

        Long attemptId = transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId
                    );

            assertNotNull(availability);

            MerchantStore store = availability.getMerchantStore();

            CheckoutAttempt attempt = new CheckoutAttempt();

            attempt.setIdempotencyKey("CHECKOUT-PERSIST-001");
            attempt.setCartId(1001L);
            attempt.setCustomerId(2001L);
            attempt.setMerchantStore(store);
            attempt.setStatus(CheckoutAttemptStatus.CREATED);

            CheckoutAttempt saved =
                    checkoutAttemptRepository.saveAndFlush(attempt);

            return saved.getId();
        });

        // Act: clear persistence context and reload.
        transactionTemplate.execute(status -> {

            entityManager.clear();

            CheckoutAttempt reloaded =
                    checkoutAttemptRepository.findById(attemptId).orElse(null);

            // Assert
            assertNotNull(reloaded);

            assertEquals(
                    "CHECKOUT-PERSIST-001",
                    reloaded.getIdempotencyKey()
            );

            assertEquals(
                    Long.valueOf(1001L),
                    reloaded.getCartId()
            );

            assertEquals(
                    Long.valueOf(2001L),
                    reloaded.getCustomerId()
            );

            assertEquals(
                    CheckoutAttemptStatus.CREATED,
                    reloaded.getStatus()
            );

            assertNotNull(reloaded.getMerchantStore());

            return null;
        });
    }
    
    @Test
    public void shouldRejectDuplicateCheckoutAttemptForSameMerchant() {

        Long availabilityId = createCommittedInventoryFixture("IDEMPOTENCY");

        Integer storeId = transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(ProductAvailability.class, availabilityId);

            MerchantStore store = availability.getMerchantStore();

            CheckoutAttempt first = new CheckoutAttempt();
            first.setIdempotencyKey("DUPLICATE-CHECKOUT-001");
            first.setCartId(1001L);
            first.setStatus(CheckoutAttemptStatus.CREATED);
            first.setMerchantStore(store);

            checkoutAttemptRepository.saveAndFlush(first);

            return store.getId();
        });

        TransactionTemplate isolatedTransaction =
                new TransactionTemplate(transactionManager);

        isolatedTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        boolean duplicateRejected = false;

        try {
            isolatedTransaction.execute(status -> {

                MerchantStore store =
                        entityManager.find(MerchantStore.class, storeId);

                CheckoutAttempt duplicate = new CheckoutAttempt();
                duplicate.setIdempotencyKey("DUPLICATE-CHECKOUT-001");
                duplicate.setCartId(1001L);
                duplicate.setStatus(CheckoutAttemptStatus.CREATED);
                duplicate.setMerchantStore(store);

                checkoutAttemptRepository.saveAndFlush(duplicate);

                return null;
            });

        } catch (RuntimeException exception) {
            duplicateRejected = true;
        }

        assertTrue(
                "Database must reject duplicate checkout keys for the same merchant",
                duplicateRejected
        );
    }

    @Test
    public void shouldReuseWinningAttemptForConcurrentSameKeyRequests()
            throws Exception {

        Long availabilityId = createCommittedInventoryFixture("IDEMPOTENCY_RACE");
        MerchantStore store = transactionTemplate.execute(status -> {
            ProductAvailability availability =
                    entityManager.find(ProductAvailability.class, availabilityId);
            return availability.getMerchantStore();
        });

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<CheckoutAttempt> first = executor.submit(() -> {
                start.await();
                return checkoutAttemptService.createOrGet(
                        "CONCURRENT-IDEMPOTENCY-KEY", 2001L, 3001L, store);
            });
            Future<CheckoutAttempt> second = executor.submit(() -> {
                start.await();
                return checkoutAttemptService.createOrGet(
                        "CONCURRENT-IDEMPOTENCY-KEY", 2001L, 3001L, store);
            });

            start.countDown();
            CheckoutAttempt firstResult = first.get(10, TimeUnit.SECONDS);
            CheckoutAttempt secondResult = second.get(10, TimeUnit.SECONDS);

            assertNotNull(firstResult);
            assertEquals(firstResult.getId(), secondResult.getId());
            CheckoutAttempt persisted = checkoutAttemptRepository
                    .findByIdempotencyKeyAndMerchantStore_Id(
                            "CONCURRENT-IDEMPOTENCY-KEY", store.getId());
            assertNotNull(persisted);
            assertEquals(firstResult.getId(), persisted.getId());
        } finally {
            executor.shutdownNow();
        }
    }
    
    @Test
    public void shouldAllowSameIdempotencyKeyForDifferentMerchants() {

        // Arrange: create inventory fixtures belonging to two merchants.
        Long firstAvailabilityId =
                createCommittedInventoryFixture("IDEMPOTENCY_A");

        Long secondAvailabilityId =
                createCommittedInventoryFixture("IDEMPOTENCY_B");

        // Persist both checkout attempts inside a transaction.
        transactionTemplate.execute(status -> {

            ProductAvailability firstAvailability =
                    entityManager.find(
                            ProductAvailability.class,
                            firstAvailabilityId);

            ProductAvailability secondAvailability =
                    entityManager.find(
                            ProductAvailability.class,
                            secondAvailabilityId);

            assertNotNull(firstAvailability);
            assertNotNull(secondAvailability);

            MerchantStore firstStore =
                    firstAvailability.getProduct().getMerchantStore();

            MerchantStore secondStore =
                    secondAvailability.getProduct().getMerchantStore();

            assertNotNull(firstStore);
            assertNotNull(secondStore);

            // Confirm these are two different merchants.
            assertNotEquals(firstStore.getId(), secondStore.getId());

            // Same idempotency key, different merchants.
            CheckoutAttempt first = new CheckoutAttempt();
            first.setIdempotencyKey("SHARED-KEY-001");
            first.setCartId(100L);
            first.setMerchantStore(firstStore);
            first.setStatus(CheckoutAttemptStatus.CREATED);

            CheckoutAttempt second = new CheckoutAttempt();
            second.setIdempotencyKey("SHARED-KEY-001");
            second.setCartId(200L);
            second.setMerchantStore(secondStore);
            second.setStatus(CheckoutAttemptStatus.CREATED);

            CheckoutAttempt savedFirst =
                    checkoutAttemptRepository.saveAndFlush(first);

            CheckoutAttempt savedSecond =
                    checkoutAttemptRepository.saveAndFlush(second);

            assertNotNull(savedFirst.getId());
            assertNotNull(savedSecond.getId());

            return null;
        });
    }
    
    private Long createCommittedCheckoutAttempt(
            Long availabilityId,
            String suffix) {

        return transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId);

            if (availability == null) {
                throw new IllegalStateException(
                        "Product availability not found");
            }

            CheckoutAttempt attempt = new CheckoutAttempt();

            attempt.setIdempotencyKey(
                    "CHECKOUT-" + suffix);

            attempt.setCartId(1000L);
            attempt.setCustomerId(2000L);
            attempt.setMerchantStore(
                    availability.getProduct().getMerchantStore());

            attempt.setStatus(CheckoutAttemptStatus.CREATED);

            CheckoutAttempt saved =
                    checkoutAttemptRepository.saveAndFlush(attempt);

            return saved.getId();
        });
    }
    
    @Test
    public void shouldNotExpireReservationWhenPaymentIsPending()
            throws Exception {

        Long availabilityId =
                createCommittedInventoryFixture("PAYMENT_PENDING_EXPIRY");

        Long checkoutAttemptId =
                createCommittedCheckoutAttempt(
                        availabilityId,
                        "PAYMENT_PENDING_EXPIRY");

        // Set checkout attempt status to PAYMENT_PENDING.
        transactionTemplate.execute(status -> {

            CheckoutAttempt attempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            checkoutAttemptId);

            assertNotNull(attempt);

            attempt.setStatus(CheckoutAttemptStatus.PAYMENT_PENDING);

            entityManager.flush();

            return null;
        });

        // Create an already-expired ACTIVE reservation.
        Long reservationId = transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId);

            CheckoutAttempt attempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            checkoutAttemptId);

            InventoryReservation reservation =
                    new InventoryReservation();

            reservation.setProductAvailability(availability);
            reservation.setCheckoutAttempt(attempt);
            reservation.setQuantity(2);
            reservation.setStatus(ReservationStatus.ACTIVE);

            reservation.setExpiresAt(
                    new Date(System.currentTimeMillis() - 60_000));

            InventoryReservation saved =
                    inventoryReservationRepository.saveAndFlush(reservation);

            return saved.getId();
        });

        // Execute actual expiration service.
        int expiredCount = reservationService.expireReservations();

        // Reservation must not be released while payment is pending.
        assertEquals(
                "Payment-pending reservation must not expire",
                0,
                expiredCount);

        InventoryReservation result = transactionTemplate.execute(status -> {

            entityManager.clear();

            return inventoryReservationRepository
                    .findById(reservationId)
                    .orElse(null);
        });

        assertNotNull(result);

        assertEquals(
                "Reservation must remain ACTIVE while payment is pending",
                ReservationStatus.ACTIVE,
                result.getStatus());

        Long protectedQuantity = transactionTemplate.execute(status ->
                inventoryReservationRepository.sumActiveReservedQuantity(
                        availabilityId,
                        ReservationStatus.ACTIVE,
                        new Date(),
                        java.util.Arrays.asList(
                                CheckoutAttemptStatus.PROCESSING,
                                CheckoutAttemptStatus.PAYMENT_PENDING,
                                CheckoutAttemptStatus.CAPTURE_PROCESSING,
                                CheckoutAttemptStatus.REQUIRES_RECONCILIATION)));
        assertEquals(Long.valueOf(2), protectedQuantity);

        Long competingAttemptId = createCommittedCheckoutAttempt(
                availabilityId, "PAYMENT_PENDING_COMPETITOR");
        CheckoutAttempt competingAttempt = new CheckoutAttempt();
        competingAttempt.setId(competingAttemptId);
        try {
            reservationService.reserve(competingAttempt, availabilityId, 9);
            org.junit.Assert.fail(
                    "Expired payment-pending reservation must continue protecting stock");
        } catch (ServiceException exception) {
            assertEquals(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    exception.getExceptionType());
        }
    }
    
    @Test
    public void shouldNotExpireReservationWhenPaymentRequiresReconciliation()
            throws Exception {

        Long availabilityId =
                createCommittedInventoryFixture("RECONCILIATION_EXPIRY");

        Long checkoutAttemptId =
                createCommittedCheckoutAttempt(
                        availabilityId,
                        "RECONCILIATION_EXPIRY");

        // Set checkout attempt status to REQUIRES_RECONCILIATION.
        transactionTemplate.execute(status -> {

            CheckoutAttempt attempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            checkoutAttemptId);

            assertNotNull(attempt);

            attempt.setStatus(
                    CheckoutAttemptStatus.REQUIRES_RECONCILIATION);

            entityManager.flush();

            return null;
        });
        
        entityManager.clear();

        CheckoutAttempt persistedAttempt =
                checkoutAttemptRepository.findById(checkoutAttemptId)
                        .orElse(null);

        assertNotNull(persistedAttempt);

        System.out.println(
                "TEST DEBUG: persisted attempt status = "
                + persistedAttempt.getStatus());

        assertEquals(
                CheckoutAttemptStatus.REQUIRES_RECONCILIATION,
                persistedAttempt.getStatus());

        // Create an already-expired ACTIVE reservation.
        Long reservationId = transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(
                            ProductAvailability.class,
                            availabilityId);

            CheckoutAttempt attempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            checkoutAttemptId);

            InventoryReservation reservation =
                    new InventoryReservation();

            reservation.setProductAvailability(availability);
            reservation.setCheckoutAttempt(attempt);
            reservation.setQuantity(2);
            reservation.setStatus(ReservationStatus.ACTIVE);

            reservation.setExpiresAt(
                    new Date(System.currentTimeMillis() - 60_000));

            InventoryReservation saved =
                    inventoryReservationRepository.saveAndFlush(reservation);

            return saved.getId();
        });

     // Execute actual expiration service.
        reservationService.expireReservations();

      

        InventoryReservation result = transactionTemplate.execute(status -> {

            entityManager.clear();

            return inventoryReservationRepository
                    .findById(reservationId)
                    .orElse(null);
        });

        assertNotNull(result);

        assertEquals(
                "Reservation must remain ACTIVE until payment is reconciled",
                ReservationStatus.ACTIVE,
                result.getStatus());

        Long competingAttemptId = createCommittedCheckoutAttempt(
                availabilityId, "RECONCILIATION_COMPETITOR");
        CheckoutAttempt competingAttempt = new CheckoutAttempt();
        competingAttempt.setId(competingAttemptId);
        try {
            reservationService.reserve(competingAttempt, availabilityId, 9);
            org.junit.Assert.fail(
                    "Expired uncertain-payment reservation must continue protecting stock");
        } catch (ServiceException exception) {
            assertEquals(
                    ServiceException.EXCEPTION_INVENTORY_MISMATCH,
                    exception.getExceptionType());
        }
    }

    @Test
    public void shouldCommitProcessingClaimOnlyWithCompletePhysicalReservations()
            throws Exception {

        Long availabilityId = createCommittedInventoryFixture("PROCESSING_CLAIM");
        Long attemptId = createCommittedCheckoutAttempt(
                availabilityId, "PROCESSING_CLAIM");
        CheckoutAttempt attempt = new CheckoutAttempt();
        attempt.setId(attemptId);

        reservationService.reserve(attempt, availabilityId, 2);

        CheckoutAttempt claimed = checkoutAttemptService.claimForProcessing(
                attemptId,
                java.util.Collections.singletonMap(availabilityId, 2));

        assertEquals(CheckoutAttemptStatus.PROCESSING, claimed.getStatus());

        entityManager.clear();
        CheckoutAttempt committedAttempt = checkoutAttemptRepository
                .findById(attemptId)
                .orElse(null);
        assertNotNull(committedAttempt);
        assertEquals(CheckoutAttemptStatus.PROCESSING, committedAttempt.getStatus());
    }
    // ---------------------------------------------------------
    // REUSABLE TEST FIXTURE HELPERS
    // ---------------------------------------------------------

    /**
     * Find an existing Country.
     * Create and persist it only if it does not exist.
     */
    private Country getOrCreateCountry() {

        try {

            return entityManager.createQuery(
                    "SELECT c FROM Country c WHERE c.isoCode = :code",
                    Country.class
            )
            .setParameter("code", "IN")
            .getSingleResult();

        } catch (NoResultException e) {

            Country country = new Country("IN");

            entityManager.persist(country);

            return country;
        }
    }

    /**
     * Find an existing Language.
     * Create and persist it only if it does not exist.
     */
    private Language getOrCreateLanguage() {

        try {

            return entityManager.createQuery(
                    "SELECT l FROM Language l WHERE l.code = :code",
                    Language.class
            )
            .setParameter("code", "en")
            .getSingleResult();

        } catch (NoResultException e) {

            Language language = new Language("en");

            entityManager.persist(language);

            return language;
        }
    }

    /**
     * Find an existing Currency.
     * Create and persist it only if it does not exist.
     */
    private Currency getOrCreateCurrency() {

        try {

            return entityManager.createQuery(
                    "SELECT c FROM Currency c WHERE c.currency = :currency",
                    Currency.class
            )
            .setParameter(
                    "currency",
                    java.util.Currency.getInstance("INR")
            )
            .getSingleResult();

        } catch (NoResultException e) {

            Currency currency = new Currency();

            currency.setCurrency(
                    java.util.Currency.getInstance("INR")
            );

            currency.setName("Indian Rupee");

            entityManager.persist(currency);

            return currency;
        }
    }

    /**
     * Find an existing MerchantStore by store code.
     * Create and persist it only if it does not exist.
     */
    private MerchantStore getOrCreateMerchantStore(
            String storeCode,
            String storeName,
            String email,
            Country country,
            Currency currency,
            Language language) {

        try {

            return entityManager.createQuery(
                    "SELECT s FROM MerchantStore s WHERE s.code = :code",
                    MerchantStore.class
            )
            .setParameter("code", storeCode)
            .getSingleResult();

        } catch (NoResultException e) {

            MerchantStore store = new MerchantStore();

            store.setStorename(storeName);
            store.setCode(storeCode);
            store.setStorephone("9876543210");
            store.setStorecity("Kochi");
            store.setStorepostalcode("682001");
            store.setStoreEmailAddress(email);

            store.setCountry(country);
            store.setDefaultLanguage(language);
            store.setLanguages(Collections.singletonList(language));
            store.setCurrency(currency);

            entityManager.persist(store);

            return store;
        }
    }

    /**
     * Find an existing Product by SKU and MerchantStore.
     * Create and persist it only if it does not exist.
     */
    private Product getOrCreateProduct(
            String sku,
            MerchantStore store) {

        try {

            return entityManager.createQuery(
                    "SELECT p FROM Product p "
                    + "WHERE p.sku = :sku "
                    + "AND p.merchantStore.code = :storeCode",
                    Product.class
            )
            .setParameter("sku", sku)
            .setParameter("storeCode", store.getCode())
            .getSingleResult();

        } catch (NoResultException e) {

            Product product = new Product();

            product.setSku(sku);
            product.setMerchantStore(store);

            entityManager.persist(product);

            return product;
        }
    }

    /**
     * Find an existing ProductAvailability for the product and store.
     * Create it only if it does not exist.
     *
     * Update the stock quantity to the requested fixture value.
     */
    private ProductAvailability getOrCreateAvailability(
            Product product,
            MerchantStore store,
            int quantity) {

        try {

            ProductAvailability availability =
                    entityManager.createQuery(
                            "SELECT pa FROM ProductAvailability pa "
                            + "WHERE pa.product.id = :productId "
                            + "AND pa.merchantStore.code = :storeCode",
                            ProductAvailability.class
                    )
                    .setParameter("productId", product.getId())
                    .setParameter("storeCode", store.getCode())
                    .getSingleResult();

            availability.setProductQuantity(quantity);

            return availability;

        } catch (NoResultException e) {

            ProductAvailability availability =
                    new ProductAvailability(product, store);

            availability.setProductQuantity(quantity);

            entityManager.persist(availability);

            return availability;
        }
    }
   
    @Test
    public void shouldExecuteInventoryReservationRepositoryQueries() {

        // Arrange: create an independent inventory record.
    	Long availabilityId =
    	        createCommittedInventoryFixture("QUERY");

    	Long activeAttemptId =
    	        createCommittedCheckoutAttempt(
    	                availabilityId, "QUERY_ACTIVE");

    	Long expiredAttemptId =
    	        createCommittedCheckoutAttempt(
    	                availabilityId, "QUERY_EXPIRED");

        Date now = new Date();
        Date futureExpiry = new Date(now.getTime() + 15 * 60 * 1000);
        Date pastExpiry = new Date(now.getTime() - 15 * 60 * 1000);

        // Act: persist one active and one expired reservation.
        transactionTemplate.execute(status -> {

            ProductAvailability availability =
                    entityManager.find(ProductAvailability.class, availabilityId);

            InventoryReservation activeReservation = new InventoryReservation();
            activeReservation.setProductAvailability(availability);
            activeReservation.setQuantity(3);
            activeReservation.setStatus(ReservationStatus.ACTIVE);
            activeReservation.setExpiresAt(futureExpiry);
            CheckoutAttempt activeAttempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            activeAttemptId);

            activeReservation.setCheckoutAttempt(activeAttempt);

            entityManager.persist(activeReservation);

            InventoryReservation expiredReservation = new InventoryReservation();
            expiredReservation.setProductAvailability(availability);
            expiredReservation.setQuantity(2);
            expiredReservation.setStatus(ReservationStatus.ACTIVE);
            expiredReservation.setExpiresAt(pastExpiry);
            CheckoutAttempt expiredAttempt =
                    entityManager.find(
                            CheckoutAttempt.class,
                            expiredAttemptId);

            expiredReservation.setCheckoutAttempt(expiredAttempt);

            entityManager.persist(expiredReservation);

            entityManager.flush();

            return null;
        });

        // Query 1: Find reservation using checkout key and inventory ID.
        InventoryReservation foundReservation =
                inventoryReservationRepository
                        .findByCheckoutAttempt_IdAndProductAvailability_Id(
                                activeAttemptId,
                                availabilityId);

        assertNotNull(foundReservation);
        assertEquals(Integer.valueOf(3), foundReservation.getQuantity());
        // Query 2: Find all reservations belonging to an idempotency key.
        List<InventoryReservation> reservations =
                inventoryReservationRepository
                        .findByCheckoutAttempt_Id(activeAttemptId);

        assertEquals(1, reservations.size());

        // Query 3: Sum only active, non-expired reserved quantities.
        Long reservedQuantity = transactionTemplate.execute(status ->
                inventoryReservationRepository.sumActiveReservedQuantity(
                        availabilityId,
                        ReservationStatus.ACTIVE,
                        new Date(),
                        Collections.emptyList()
                )
        );

        assertEquals(Long.valueOf(3), reservedQuantity);

        // Query 4: Find active reservations whose expiry has passed.
        List<InventoryReservation> expiredReservations =
                inventoryReservationRepository
                        .findByStatusAndExpiresAtLessThanEqual(
                                ReservationStatus.ACTIVE,
                                new Date()
                        );

        assertTrue(expiredReservations.stream().anyMatch(
                reservation ->
                        expiredAttemptId.equals(
                                reservation.getCheckoutAttempt().getId())
        ));
    }
    
    private Long createCommittedInventoryFixture(String suffix) {

        return transactionTemplate.execute(status -> {

            Country country = getOrCreateCountry();
            Language language = getOrCreateLanguage();
            Currency currency = getOrCreateCurrency();

            MerchantStore store = getOrCreateMerchantStore(
                    "TEST_STORE_" + suffix,
                    "Test Store " + suffix,
                    suffix.toLowerCase() + "@example.com",
                    country,
                    currency,
                    language
            );

            Product product = getOrCreateProduct(
                    "TEST_PRODUCT_" + suffix,
                    store
            );

            ProductAvailability availability =
                    getOrCreateAvailability(product, store, 10);

            entityManager.flush();

            return availability.getId();
        });
    }
    
    
}
