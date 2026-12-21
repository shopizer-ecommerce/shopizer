package com.salesmanager.test.shop.integration.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import java.math.BigDecimal;
import java.util.Date;

import javax.annotation.Resource;

import com.salesmanager.core.model.payments.Payment;
import com.salesmanager.core.model.payments.PaymentType;
import com.salesmanager.core.model.payments.Transaction;
import com.salesmanager.core.model.payments.TransactionType;

import com.salesmanager.core.business.repositories.inventory.checkout.CheckoutAttemptRepository;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttemptStatus;
import com.salesmanager.shop.store.controller.order.facade.OrderFacade;
import com.salesmanager.core.modules.integration.IntegrationException;
import com.salesmanager.core.modules.integration.payment.model.PaymentModule;
import com.salesmanager.core.model.system.IntegrationModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import com.salesmanager.core.business.constants.Constants;
import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.repositories.catalog.product.availability.ProductAvailabilityRepository;
import com.salesmanager.core.business.repositories.customer.CustomerRepository;
import com.salesmanager.core.business.repositories.inventory.reservation.InventoryReservationRepository;
import com.salesmanager.core.business.repositories.order.OrderRepository;
import com.salesmanager.core.business.services.catalog.product.ProductService;
import com.salesmanager.core.business.services.inventory.checkout.CheckoutAttemptService;
import com.salesmanager.core.business.services.merchant.MerchantStoreService;
import com.salesmanager.core.business.services.order.OrderService;
import com.salesmanager.core.business.services.payments.PaymentService;
import com.salesmanager.core.business.services.reference.language.LanguageService;
import com.salesmanager.core.business.services.shoppingcart.ShoppingCartService;
import com.salesmanager.core.model.catalog.product.Product;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.customer.Customer;
import com.salesmanager.core.model.customer.CustomerGender;
import com.salesmanager.core.model.inventory.reservation.InventoryReservation;
import com.salesmanager.core.model.inventory.reservation.ReservationStatus;
import com.salesmanager.core.model.merchant.MerchantStore;
import com.salesmanager.core.model.order.Order;
import com.salesmanager.core.model.order.OrderSummary;
import com.salesmanager.core.model.order.OrderTotalSummary;
import com.salesmanager.core.model.reference.language.Language;
import com.salesmanager.core.model.shoppingcart.ShoppingCart;
import com.salesmanager.core.model.shoppingcart.ShoppingCartItem;
import com.salesmanager.core.model.system.IntegrationConfiguration;
import com.salesmanager.shop.model.catalog.product.ReadableProduct;
import com.salesmanager.shop.model.customer.PersistableCustomer;
import com.salesmanager.shop.model.customer.address.Address;
import com.salesmanager.shop.model.order.transaction.PersistablePayment;
import com.salesmanager.shop.model.order.v1.PersistableOrder;
import com.salesmanager.shop.model.store.ReadableMerchantStore;
import com.salesmanager.shop.store.security.AuthenticationRequest;
import com.salesmanager.shop.store.security.AuthenticationResponse;
import com.salesmanager.test.shop.common.ServicesTestSupport;

class CheckoutReservationIntegrationTest extends ServicesTestSupport {

    @Autowired
    private ProductAvailabilityRepository productAvailabilityRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private LanguageService languageService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private InventoryReservationRepository inventoryReservationRepository;

    @Autowired
    private MerchantStoreService merchantStoreService;

    @Autowired
    private ProductService productService;

    @Autowired
    private ShoppingCartService shoppingCartService;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private CheckoutAttemptService checkoutAttemptService;

    @Autowired
    private CheckoutAttemptRepository checkoutAttemptRepository;

    @Autowired
    private OrderFacade orderFacade;
    
    @Autowired
    private OrderRepository orderRepository;

    private MerchantStore testStore;
    private IntegrationConfiguration originalMoneyOrderConfiguration;

    @BeforeEach
    void configureMoneyOrderForCheckoutTest() throws Exception {
        testStore = merchantStoreService.getByCode(Constants.DEFAULT_STORE);
        if (testStore == null) {
            throw new IllegalStateException("DEFAULT store not found");
        }

        Map<String, IntegrationConfiguration> existingConfigurations =
                paymentService.getPaymentModulesConfigured(testStore);

        originalMoneyOrderConfiguration = existingConfigurations.get("moneyorder");

        IntegrationConfiguration configuration = new IntegrationConfiguration();
        configuration.setModuleCode("moneyorder");
        configuration.setActive(true);
        configuration.setDefaultSelected(true);

        Map<String, String> integrationKeys = new HashMap<>();
        integrationKeys.put("address", "Test Money Order Payment Address");
        configuration.setIntegrationKeys(integrationKeys);

        paymentService.savePaymentModuleConfiguration(configuration, testStore);
    }

    @AfterEach
    void restoreMoneyOrderConfiguration() throws Exception {
        if (testStore == null) {
            return;
        }

        if (originalMoneyOrderConfiguration != null) {
            paymentService.savePaymentModuleConfiguration(
                    originalMoneyOrderConfiguration, testStore);
        } else {
            paymentService.removePaymentModuleConfiguration("moneyorder", testStore);
        }
    }
    @Resource(name = "paymentModules")
    private Map<String, PaymentModule> paymentModules;

    private PaymentModule originalMoneyOrderModule;
    private FakePaymentModule fakePaymentModule;

    private enum PaymentOutcome {
        SUCCESS,
        PAYMENT_DECLINED,
        UNKNOWN_OUTCOME
    }
    
    /**
     * Insufficient inventory must reject checkout and leave no reservation behind.
     */
    @Test
    void shouldRejectCheckoutWhenRequestedQuantityExceedsStock() throws Exception {
        CheckoutFixture fixture = createFixture(1, 2);

        ResponseEntity<String> response =
                executeCheckout(fixture, newIdempotencyKey());

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());

        ProductAvailability refreshedAvailability =
                productAvailabilityRepository.findById(
                        fixture.availabilities.get(0).getId())
                        .orElseThrow(() -> new IllegalStateException(
                                "Inventory record not found"));

        assertEquals(1, refreshedAvailability.getProductQuantity());

        assertEquals(
                0,
                inventoryReservationRepository
                        .findByProductAvailability_Id(refreshedAvailability.getId())
                        .size(),
                "Rejected checkout must not leave an inventory reservation");
    }

    /**
     * A successful checkout should create one ACTIVE reservation without
     * immediately decrementing physical inventory.
     */
    @Test
    void shouldReserveInventoryAndKeepPhysicalStockUnchanged() throws Exception {
        CheckoutFixture fixture = createFixture(5, 1);

        ResponseEntity<String> response =
                executeCheckout(fixture, newIdempotencyKey());

        assertEquals(HttpStatus.OK, response.getStatusCode());

        ProductAvailability refreshedAvailability =
                productAvailabilityRepository.findById(
                        fixture.availabilities.get(0).getId())
                        .orElseThrow(() -> new IllegalStateException(
                                "Inventory record not found"));

        assertEquals(
                5,
                refreshedAvailability.getProductQuantity(),
                "Physical stock must remain unchanged while reservation is active");

        List<InventoryReservation> reservations =
                inventoryReservationRepository.findByProductAvailability_Id(
                        refreshedAvailability.getId());

        assertEquals(1, reservations.size());
        assertEquals(ReservationStatus.ACTIVE, reservations.get(0).getStatus());
        assertEquals(1, reservations.get(0).getQuantity());
    }

    @Test
    void shouldAllowCheckoutWithoutIdempotencyHeader() throws Exception {
        CheckoutFixture fixture = createFixture(5, 1);

        ResponseEntity<String> response = executeCheckout(fixture, null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    /**
     * All physical products in a single cart should be reserved by one checkout.
     */
    @Test
    void shouldReserveMultipleProductsInSingleCheckout() throws Exception {
        CheckoutFixture fixture = createFixture(5, 1, 2);

        ResponseEntity<String> response =
                executeCheckout(fixture, newIdempotencyKey());

        assertEquals(HttpStatus.OK, response.getStatusCode());

        for (int i = 0; i < fixture.availabilities.size(); i++) {
            ProductAvailability availability = fixture.availabilities.get(i);

            ProductAvailability refreshedAvailability =
                    productAvailabilityRepository.findById(availability.getId())
                            .orElseThrow(() -> new IllegalStateException(
                                    "Inventory record not found"));

            assertEquals(
                    5,
                    refreshedAvailability.getProductQuantity(),
                    "Physical stock should not be deducted during reservation");

            List<InventoryReservation> reservations =
                    inventoryReservationRepository
                            .findByProductAvailability_Id(availability.getId());

            assertEquals(1, reservations.size());
            assertEquals(ReservationStatus.ACTIVE, reservations.get(0).getStatus());
            assertEquals(
                    fixture.quantities.get(i),
                    reservations.get(0).getQuantity(),
                    "Each product should be reserved for its cart quantity");
        }
    }

    /**
     * Repeating the same checkout request with the same idempotency key must
     * not create a second reservation or a second order.
     *
     * This test is intentionally a regression test: with the current facade
     * implementation, createOrGet returns the existing attempt, but the facade
     * still proceeds to processOrder. If a duplicate order is created, this
     * test exposes the missing completed/in-progress replay guard.
     */
    
    
    @Test
    void shouldNotCreateDuplicateOrderOrPaymentForDuplicateCheckout()
            throws Exception {

        originalMoneyOrderModule = paymentModules.get("moneyorder");
        fakePaymentModule = new FakePaymentModule();

        try {
            // Use the fake gateway instead of a real external payment provider.
            paymentModules.put("moneyorder", fakePaymentModule);

            CheckoutFixture fixture = createFixture(5, 1);
            String idempotencyKey = newIdempotencyKey();

            // --------------------------------------------------
            // FIRST CHECKOUT
            // --------------------------------------------------

            ResponseEntity<String> firstResponse =
                    executeCheckout(
                            fixture,
                            idempotencyKey,
                            "CREDITCARD");

            assertEquals(HttpStatus.OK, firstResponse.getStatusCode());

            CheckoutAttempt firstAttempt =
                    checkoutAttemptRepository
                            .findByIdempotencyKeyAndMerchantStore_Id(
                                    idempotencyKey,
                                    fixture.merchantStore.getId());

            assertNotNull(firstAttempt);
            assertNotNull(firstAttempt.getOrderId());

            Long originalOrderId = firstAttempt.getOrderId();

            long ordersAfterFirstCheckout =
                    countOrdersForCart(
                            fixture.cart.getShoppingCartCode());

            int reservationsAfterFirstCheckout =
                    inventoryReservationRepository
                            .findByProductAvailability_Id(
                                    fixture.availabilities.get(0).getId())
                            .size();

            ProductAvailability availabilityAfterFirstCheckout =
                    productAvailabilityRepository.findById(
                            fixture.availabilities.get(0).getId())
                            .orElseThrow();

            Integer stockAfterFirstCheckout =
                    availabilityAfterFirstCheckout.getProductQuantity();

            int paymentCallsAfterFirstCheckout =
                    fakePaymentModule.getAuthorizeAndCaptureCalls();

            assertEquals(1, ordersAfterFirstCheckout);
            assertEquals(1, reservationsAfterFirstCheckout);
            assertEquals(1, paymentCallsAfterFirstCheckout);

            // --------------------------------------------------
            // RETRY WITH THE SAME IDEMPOTENCY KEY
            // --------------------------------------------------

            ResponseEntity<String> retryResponse =
                    executeCheckout(
                            fixture,
                            idempotencyKey,
                            "CREDITCARD");

            // --------------------------------------------------
            // VERIFY NO DUPLICATE PROCESSING
            // --------------------------------------------------

            CheckoutAttempt attemptAfterRetry =
                    checkoutAttemptRepository
                            .findByIdempotencyKeyAndMerchantStore_Id(
                                    idempotencyKey,
                                    fixture.merchantStore.getId());

            assertNotNull(attemptAfterRetry);

            assertEquals(
                    originalOrderId,
                    attemptAfterRetry.getOrderId(),
                    "Retry must return/reuse the original order");

            assertEquals(
                    ordersAfterFirstCheckout,
                    countOrdersForCart(
                            fixture.cart.getShoppingCartCode()),
                    "Retry must not create another order");

            assertEquals(
                    reservationsAfterFirstCheckout,
                    inventoryReservationRepository
                            .findByProductAvailability_Id(
                                    fixture.availabilities.get(0).getId())
                            .size(),
                    "Retry must not create another reservation");

            assertEquals(
                    paymentCallsAfterFirstCheckout,
                    fakePaymentModule.getAuthorizeAndCaptureCalls(),
                    "Retry must not invoke the payment gateway again");

            ProductAvailability availabilityAfterRetry =
                    productAvailabilityRepository.findById(
                            fixture.availabilities.get(0).getId())
                            .orElseThrow();

            assertEquals(
                    stockAfterFirstCheckout,
                    availabilityAfterRetry.getProductQuantity(),
                    "Retry must not deduct physical inventory again");
        } finally {

            if (originalMoneyOrderModule != null) {
                paymentModules.put(
                        "moneyorder",
                        originalMoneyOrderModule);
            }
        }
    }

    /**
     * An idempotency key is bound to the original cart and cannot be reused
     * for a different cart in the same merchant store.
     */
    @Test
    void shouldRejectIdempotencyKeyReuseWithDifferentCart() throws Exception {
        CheckoutFixture fixture = createFixture(5, 1);
        String idempotencyKey = newIdempotencyKey();

        checkoutAttemptService.createOrGet(
                idempotencyKey,
                fixture.cart.getId(),
                fixture.customer.getId(),
                fixture.merchantStore);

        assertThrows(
                ServiceException.class,
                () -> checkoutAttemptService.createOrGet(
                        idempotencyKey,
                        fixture.cart.getId() + 9999L,
                        fixture.customer.getId(),
                        fixture.merchantStore),
                "The same key must not be reused for a different cart");
    }

    /**
     * An idempotency key is also bound to the original customer.
     */
    @Test
    void shouldRejectIdempotencyKeyReuseWithDifferentCustomer() throws Exception {
        CheckoutFixture fixture = createFixture(5, 1);
        String idempotencyKey = newIdempotencyKey();

        checkoutAttemptService.createOrGet(
                idempotencyKey,
                fixture.cart.getId(),
                fixture.customer.getId(),
                fixture.merchantStore);

        assertThrows(
                ServiceException.class,
                () -> checkoutAttemptService.createOrGet(
                        idempotencyKey,
                        fixture.cart.getId(),
                        fixture.customer.getId() + 9999L,
                        fixture.merchantStore),
                "The same key must not be reused for a different customer");
    }
    
    @Test
    void shouldConfirmReservationAfterSuccessfulPaymentCapture()
            throws Exception {

        originalMoneyOrderModule = paymentModules.get("moneyorder");

        fakePaymentModule = new FakePaymentModule();
        
        try {
            paymentModules.put("moneyorder", fakePaymentModule);

            CheckoutFixture fixture = createFixture(5, 2);

            ResponseEntity<String> response = executeCheckout(
                    fixture,
                    newIdempotencyKey(),
                    "CREDITCARD");

            assertEquals(HttpStatus.OK, response.getStatusCode());

            assertEquals(
                    1,
                    fakePaymentModule.getAuthorizeAndCaptureCalls(),
                    "Payment gateway should be called exactly once");

            ProductAvailability refreshedAvailability =
                    productAvailabilityRepository.findById(
                            fixture.availabilities.get(0).getId())
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Inventory record not found"));

            assertEquals(
                    3,
                    refreshedAvailability.getProductQuantity(),
                    "Successful payment should deduct the reserved quantity");

            List<InventoryReservation> reservations =
                    inventoryReservationRepository
                            .findByProductAvailability_Id(
                                    refreshedAvailability.getId());

            assertEquals(1, reservations.size());

            assertEquals(
                    ReservationStatus.CONFIRMED,
                    reservations.get(0).getStatus());

            assertEquals(2, reservations.get(0).getQuantity());

        } finally {

            if (originalMoneyOrderModule != null) {
                paymentModules.put(
                        "moneyorder",
                        originalMoneyOrderModule);
            }
        }
    }
    
    @Test
    void shouldKeepReservationActiveAfterSuccessfulAuthorization()
            throws Exception {

        originalMoneyOrderModule = paymentModules.get("moneyorder");
        fakePaymentModule = new FakePaymentModule();
        IntegrationConfiguration configuration =
                paymentService.getPaymentModulesConfigured(testStore)
                        .get("moneyorder");

        assertNotNull(configuration);

        Map<String, String> integrationKeys =
                new HashMap<>(configuration.getIntegrationKeys());

        integrationKeys.put("transaction", "AUTHORIZE");

        configuration.setIntegrationKeys(integrationKeys);

        paymentService.savePaymentModuleConfiguration(
                configuration,
                testStore);
        
        try {
            paymentModules.put("moneyorder", fakePaymentModule);

            CheckoutFixture fixture = createFixture(5, 2);

            ResponseEntity<String> response = executeCheckout(
                    fixture,
                    newIdempotencyKey(),
                    "CREDITCARD",
                    "AUTHORIZE");

            assertEquals(HttpStatus.OK, response.getStatusCode());

            assertEquals(1, fakePaymentModule.getAuthorizeCalls());
            assertEquals(0, fakePaymentModule.getAuthorizeAndCaptureCalls());
            assertEquals(0, fakePaymentModule.getCaptureCalls());

            ProductAvailability refreshedAvailability =
                    productAvailabilityRepository.findById(
                            fixture.availabilities.get(0).getId())
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Inventory record not found"));

            assertEquals(
                    5,
                    refreshedAvailability.getProductQuantity(),
                    "Authorization alone must not deduct physical stock");

            List<InventoryReservation> reservations =
                    inventoryReservationRepository
                            .findByProductAvailability_Id(
                                    refreshedAvailability.getId());

            assertEquals(1, reservations.size());
            assertEquals(
                    ReservationStatus.ACTIVE,
                    reservations.get(0).getStatus());

            assertEquals(2, reservations.get(0).getQuantity());

        } finally {
            if (originalMoneyOrderModule != null) {
                paymentModules.put("moneyorder", originalMoneyOrderModule);
            }
        }
    }
    @Test
    void shouldReleaseReservationWhenPaymentIsDeclined()
            throws Exception {

        originalMoneyOrderModule = paymentModules.get("moneyorder");

        fakePaymentModule = new FakePaymentModule();

        fakePaymentModule.setPaymentOutcome(
                PaymentOutcome.PAYMENT_DECLINED);

        try {

            paymentModules.put("moneyorder", fakePaymentModule);

            CheckoutFixture fixture = createFixture(5, 2);

            ResponseEntity<String> response = executeCheckout(
                    fixture,
                    newIdempotencyKey(),
                    "CREDITCARD");

            // Payment should not be successful.
            assertNotEquals(
                    HttpStatus.OK,
                    response.getStatusCode());

            assertEquals(
                    1,
                    fakePaymentModule.getAuthorizeAndCaptureCalls(),
                    "Payment gateway should be called exactly once");

            ProductAvailability refreshedAvailability =
                    productAvailabilityRepository.findById(
                            fixture.availabilities.get(0).getId())
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Inventory record not found"));

            // Physical stock must remain unchanged.
            assertEquals(
                    5,
                    refreshedAvailability.getProductQuantity(),
                    "Declined payment must not deduct physical inventory");

            List<InventoryReservation> reservations =
                    inventoryReservationRepository
                            .findByProductAvailability_Id(
                                    refreshedAvailability.getId());

            assertEquals(1, reservations.size());

            assertEquals(
                    ReservationStatus.RELEASED,
                    reservations.get(0).getStatus(),
                    "Definitive payment decline must release reservation");

        } finally {

            if (originalMoneyOrderModule != null) {
                paymentModules.put(
                        "moneyorder",
                        originalMoneyOrderModule);
            }
        }
    }
    
    @Test
    void shouldKeepReservationActiveWhenPaymentOutcomeIsUnknown()
            throws Exception {

        originalMoneyOrderModule = paymentModules.get("moneyorder");
        fakePaymentModule = new FakePaymentModule();

        fakePaymentModule.setPaymentOutcome(PaymentOutcome.UNKNOWN_OUTCOME);

        try {
            paymentModules.put("moneyorder", fakePaymentModule);

            CheckoutFixture fixture = createFixture(5, 2);
            String idempotencyKey = newIdempotencyKey();

            ResponseEntity<String> response = executeCheckout(
                    fixture,
                    idempotencyKey,
                    "CREDITCARD");

            assertNotEquals(
                    HttpStatus.OK,
                    response.getStatusCode(),
                    "Checkout must not report success when payment outcome is unknown");

            assertEquals(
                    1,
                    fakePaymentModule.getAuthorizeAndCaptureCalls(),
                    "Payment gateway should be called exactly once");

            // Physical inventory must remain unchanged.
            ProductAvailability availability =
                    productAvailabilityRepository.findById(
                            fixture.availabilities.get(0).getId())
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Inventory record not found"));

            assertEquals(
                    5,
                    availability.getProductQuantity(),
                    "Unknown payment outcome must not deduct physical stock");

            // Reservation must remain ACTIVE.
            List<InventoryReservation> reservations =
                    inventoryReservationRepository
                            .findByProductAvailability_Id(
                                    availability.getId());

            assertEquals(1, reservations.size());

            assertEquals(
                    ReservationStatus.ACTIVE,
                    reservations.get(0).getStatus(),
                    "Reservation must remain active for reconciliation");

            // Checkout attempt must require reconciliation.
            CheckoutAttempt attempt =
                    checkoutAttemptRepository
                            .findByIdempotencyKeyAndMerchantStore_Id(
                                    idempotencyKey,
                                    fixture.merchantStore.getId());

            assertNotNull(attempt, "Checkout attempt should exist");

            assertEquals(
                    CheckoutAttemptStatus.REQUIRES_RECONCILIATION,
                    attempt.getStatus(),
                    "Unknown payment outcome must require reconciliation");

        } finally {

            if (originalMoneyOrderModule != null) {
                paymentModules.put(
                        "moneyorder",
                        originalMoneyOrderModule);
            }
        }
    }
    
    @Test
    void shouldPreventDuplicateCaptureAndInventoryDeduction()
            throws Exception {

        originalMoneyOrderModule = paymentModules.get("moneyorder");
        fakePaymentModule = new FakePaymentModule();

        IntegrationConfiguration configuration =
                paymentService.getPaymentModulesConfigured(testStore)
                        .get("moneyorder");

        assertNotNull(configuration);

        Map<String, String> integrationKeys =
                new HashMap<>(configuration.getIntegrationKeys());

        integrationKeys.put("transaction", "AUTHORIZE");

        configuration.setIntegrationKeys(integrationKeys);

        paymentService.savePaymentModuleConfiguration(
                configuration,
                testStore);

        try {
            paymentModules.put("moneyorder", fakePaymentModule);

            CheckoutFixture fixture = createFixture(5, 2);

            // Step 1: Authorize payment and reserve inventory.
            ResponseEntity<String> checkoutResponse = executeCheckout(
                    fixture,
                    newIdempotencyKey(),
                    "CREDITCARD",
                    "AUTHORIZE");

            assertEquals(
                    HttpStatus.OK,
                    checkoutResponse.getStatusCode());

            assertEquals(1, fakePaymentModule.getAuthorizeCalls());

            // Find the order created by checkout.
            Order foundOrder = orderRepository.findAll()
                    .stream()
                    .filter(o -> Objects.equals(
                            fixture.cart.getShoppingCartCode(),
                            o.getShoppingCartCode()))
                    .findFirst()
                    .orElseThrow(() ->
                            new IllegalStateException("Checkout order not found"));

            Order order = orderService.getOrder(
                    foundOrder.getId(),
                    fixture.merchantStore);

            assertNotNull(order, "Order should be loaded with its history");

            Language language = languageService.getByCode("en");

            assertNotNull(language);

            // Before capture, physical stock must remain unchanged.
            ProductAvailability availability =
                    productAvailabilityRepository.findById(
                            fixture.availabilities.get(0).getId())
                            .orElseThrow(() ->
                                    new IllegalStateException(
                                            "Inventory record not found"));

            assertEquals(5, availability.getProductQuantity());
            CheckoutAttempt attempt =
                    checkoutAttemptRepository.findByOrderId(order.getId());

            System.out.println("Checkout attempt ID: " + attempt.getId());
            System.out.println("Checkout attempt status: " + attempt.getStatus());
            // Step 2: First capture should succeed.
            orderFacade.captureOrder(
                    fixture.merchantStore,
                    order,
                    fixture.customer,
                    language);

            assertEquals(
                    1,
                    fakePaymentModule.getCaptureCalls(),
                    "Gateway should receive exactly one capture request");

            availability = productAvailabilityRepository.findById(
                    fixture.availabilities.get(0).getId())
                    .orElseThrow();

            assertEquals(
                    3,
                    availability.getProductQuantity(),
                    "Successful capture should deduct reserved quantity");

            List<InventoryReservation> reservations =
                    inventoryReservationRepository
                            .findByProductAvailability_Id(
                                    availability.getId());

            assertEquals(1, reservations.size());

            assertEquals(
                    ReservationStatus.CONFIRMED,
                    reservations.get(0).getStatus());

            // Step 3: Second capture must be rejected.
            assertThrows(
                    Exception.class,
                    () -> orderFacade.captureOrder(
                            fixture.merchantStore,
                            order,
                            fixture.customer,
                            language),
                    "Already-confirmed checkout must not be captured again");

            // Gateway must not receive another capture request.
            assertEquals(
                    1,
                    fakePaymentModule.getCaptureCalls(),
                    "Duplicate capture must be rejected before reaching the gateway");

            // Physical stock must still be 3.
            availability = productAvailabilityRepository.findById(
                    fixture.availabilities.get(0).getId())
                    .orElseThrow();

            assertEquals(
                    3,
                    availability.getProductQuantity(),
                    "Duplicate capture must not deduct inventory twice");

        } finally {

            if (originalMoneyOrderModule != null) {
                paymentModules.put(
                        "moneyorder",
                        originalMoneyOrderModule);
            }
        }
    }

    // ---------------------------------------------------------------------
    // Reusable test fixture and checkout helpers
    // ---------------------------------------------------------------------

    /**
     * Creates a customer, one cart and the requested number of products.
     * Each product receives the same starting physical stock.
     */
    private CheckoutFixture createFixture(
            int physicalStock,
            int... requestedQuantities) throws Exception {

        if (requestedQuantities == null || requestedQuantities.length == 0) {
            throw new IllegalArgumentException(
                    "At least one product quantity is required");
        }

        ReadableMerchantStore readableStore = fetchStore();
        assertNotNull(readableStore);

        MerchantStore merchantStore =
                merchantStoreService.getByCode(Constants.DEFAULT_STORE);
        assertNotNull(merchantStore);

        CustomerTestContext customerContext = registerAndLoginCustomer();

        Customer customer = customerRepository.findByNick(
                customerContext.getEmail(), Constants.DEFAULT_STORE);

        assertNotNull(customer, "Registered customer should exist");
        assertNotNull(customer.getId());
        assertNotNull(customer.getBilling());
        assertNotNull(customer.getDelivery());

        ShoppingCart cart = new ShoppingCart();
        cart.setMerchantStore(merchantStore);
        cart.setCustomerId(customer.getId());
        cart.setShoppingCartCode(newIdempotencyKey());

        List<ProductAvailability> availabilities = new ArrayList<>();
        List<Integer> quantities = new ArrayList<>();

        for (int quantity : requestedQuantities) {
            if (quantity <= 0) {
                throw new IllegalArgumentException(
                        "Requested product quantity must be positive");
            }

            String uniqueCode = "reservation_test_"
                    + UUID.randomUUID().toString().replace("-", "");

            ReadableProduct readableProduct = sampleProduct(uniqueCode);
            assertNotNull(readableProduct);
            assertNotNull(readableProduct.getId());

            ProductAvailability availability =
                    getProductAvailability(readableProduct, readableStore);

            availability.setProductQuantity(physicalStock);
            productAvailabilityRepository.saveAndFlush(availability);
            availabilities.add(availability);

            Product productEntity = productService
                    .retrieveById(readableProduct.getId(), merchantStore)
                    .orElseThrow(() -> new IllegalStateException(
                            "Test product not found"));

            ShoppingCartItem cartItem =
                    shoppingCartService.populateShoppingCartItem(
                            productEntity, merchantStore);

            cartItem.setQuantity(quantity);
            cartItem.setShoppingCart(cart);
            cart.getLineItems().add(cartItem);
            quantities.add(quantity);
        }

        shoppingCartService.saveOrUpdate(cart);

        ShoppingCart persistedCart =
                shoppingCartService.getById(cart.getId(), merchantStore);

        assertNotNull(persistedCart);
        assertNotNull(persistedCart.getShoppingCartCode());
        assertEquals(customer.getId(), persistedCart.getCustomerId());
        assertEquals(
                requestedQuantities.length,
                persistedCart.getLineItems().size(),
                "Cart should contain the expected number of products");

        return new CheckoutFixture(
                customer,
                customerContext,
                merchantStore,
                persistedCart,
                availabilities,
                quantities,
                calculatePaymentAmount(
                        persistedCart, customer, merchantStore));
    }

    private String calculatePaymentAmount(
            ShoppingCart cart,
            Customer customer,
            MerchantStore merchantStore) throws Exception {

        Language language = languageService.getByCode("en");
        assertNotNull(language, "English language should exist");

        OrderSummary orderSummary = new OrderSummary();
        orderSummary.setProducts(new ArrayList<>(cart.getLineItems()));

        OrderTotalSummary totalSummary =
                orderService.caculateOrderTotal(
                        orderSummary,
                        customer,
                        merchantStore,
                        language);

        assertNotNull(totalSummary);
        assertNotNull(totalSummary.getTotal());

        return totalSummary.getTotal().toPlainString();
    }

    private ResponseEntity<String> executeCheckout(
            CheckoutFixture fixture,
            String idempotencyKey) {

        PersistableOrder checkoutOrder = new PersistableOrder();
        checkoutOrder.setCurrency(fixture.merchantStore.getCurrency().getCode());

        PersistablePayment payment = new PersistablePayment();
        payment.setAmount(fixture.paymentAmount);
        payment.setPaymentType("MONEYORDER");
        payment.setPaymentModule("moneyorder");
        payment.setTransactionType("AUTHORIZECAPTURE");
        checkoutOrder.setPayment(payment);

        HttpHeaders headers = new HttpHeaders();
        headers.putAll(fixture.customerContext.getHeaders());
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }

        HttpEntity<PersistableOrder> request =
                new HttpEntity<>(checkoutOrder, headers);

        String checkoutUrl = "/api/v1/auth/cart/"
                + fixture.cart.getShoppingCartCode()
                + "/checkout";

        return testRestTemplate.exchange(
                checkoutUrl,
                HttpMethod.POST,
                request,
                String.class);
    }
    
    private ResponseEntity<String> executeCheckout(
            CheckoutFixture fixture,
            String idempotencyKey,
            String paymentType) {

        PersistableOrder checkoutOrder = new PersistableOrder();
        checkoutOrder.setCurrency(fixture.merchantStore.getCurrency().getCode());

        PersistablePayment payment = new PersistablePayment();
        payment.setAmount(fixture.paymentAmount);
        payment.setPaymentType(paymentType);
        payment.setPaymentModule("moneyorder");
        payment.setTransactionType("AUTHORIZECAPTURE");

        checkoutOrder.setPayment(payment);

        HttpHeaders headers = new HttpHeaders();
        headers.putAll(fixture.customerContext.getHeaders());
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);

        HttpEntity<PersistableOrder> request =
                new HttpEntity<>(checkoutOrder, headers);

        String checkoutUrl = "/api/v1/auth/cart/"
                + fixture.cart.getShoppingCartCode()
                + "/checkout";

        return testRestTemplate.exchange(
                checkoutUrl,
                HttpMethod.POST,
                request,
                String.class);
    }
    
    private ResponseEntity<String> executeCheckout(
            CheckoutFixture fixture,
            String idempotencyKey,
            String paymentType,
            String transactionType) {

        PersistableOrder checkoutOrder = new PersistableOrder();
        checkoutOrder.setCurrency(
                fixture.merchantStore.getCurrency().getCode());

        PersistablePayment payment = new PersistablePayment();
        payment.setAmount(fixture.paymentAmount);
        payment.setPaymentType(paymentType);
        payment.setPaymentModule("moneyorder");
        payment.setTransactionType(transactionType);

        checkoutOrder.setPayment(payment);

        HttpHeaders headers = new HttpHeaders();
        headers.putAll(fixture.customerContext.getHeaders());
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", idempotencyKey);

        HttpEntity<PersistableOrder> request =
                new HttpEntity<>(checkoutOrder, headers);

        String checkoutUrl = "/api/v1/auth/cart/"
                + fixture.cart.getShoppingCartCode()
                + "/checkout";

        return testRestTemplate.exchange(
                checkoutUrl,
                HttpMethod.POST,
                request,
                String.class);
    }

    private long countOrdersForCart(String shoppingCartCode) {
        return orderRepository.findAll()
                .stream()
                .filter(order -> Objects.equals(
                        shoppingCartCode, order.getShoppingCartCode()))
                .count();
    }

    private String newIdempotencyKey() {
        return UUID.randomUUID().toString();
    }

    private CustomerTestContext registerAndLoginCustomer() {
        String email = "r_"
                + UUID.randomUUID().toString().replace("-", "")
                + "@test.com";

        String password = "clear123";

        PersistableCustomer customer = new PersistableCustomer();
        customer.setEmailAddress(email);
        customer.setPassword(password);
        customer.setGender(CustomerGender.M.name());
        customer.setLanguage("en");
        customer.setStoreCode(Constants.DEFAULT_STORE);

        Address billing = new Address();
        billing.setFirstName("Reservation");
        billing.setLastName("Test");
        billing.setCountry("BE");
        customer.setBilling(billing);

        Address delivery = new Address();
        delivery.setFirstName("Reservation");
        delivery.setLastName("Test");
        delivery.setCountry("BE");
        customer.setDelivery(delivery);

        HttpEntity<PersistableCustomer> registrationRequest =
                new HttpEntity<>(customer, getHeader());

        ResponseEntity<PersistableCustomer> registrationResponse =
                testRestTemplate.postForEntity(
                        "/api/v1/customer/register",
                        registrationRequest,
                        PersistableCustomer.class);

        assertEquals(HttpStatus.OK, registrationResponse.getStatusCode());

        AuthenticationRequest login =
                new AuthenticationRequest(email, password);

        HttpEntity<AuthenticationRequest> loginRequest =
                new HttpEntity<>(login);

        ResponseEntity<AuthenticationResponse> loginResponse =
                testRestTemplate.postForEntity(
                        "/api/v1/customer/login",
                        loginRequest,
                        AuthenticationResponse.class);

        assertEquals(HttpStatus.OK, loginResponse.getStatusCode());
        assertNotNull(loginResponse.getBody());
        assertNotNull(loginResponse.getBody().getToken());

        HttpHeaders customerHeaders = new HttpHeaders();
        customerHeaders.setContentType(MediaType.APPLICATION_JSON);
        customerHeaders.setBearerAuth(loginResponse.getBody().getToken());

        return new CustomerTestContext(email, customerHeaders);
    }

    private ProductAvailability getProductAvailability(
            ReadableProduct product,
            ReadableMerchantStore store) {

        List<ProductAvailability> availabilities =
                productAvailabilityRepository.findMatchingAvailability(
                        product.getId(),
                        null,
                        store.getId(),
                        Constants.ALL_REGIONS);

        if (availabilities == null || availabilities.size() != 1) {
            throw new IllegalStateException(
                    "Expected exactly one physical inventory record");
        }

        return availabilities.get(0);
    }

    private static class CheckoutFixture {
        private final Customer customer;
        private final CustomerTestContext customerContext;
        private final MerchantStore merchantStore;
        private final ShoppingCart cart;
        private final List<ProductAvailability> availabilities;
        private final List<Integer> quantities;
        private final String paymentAmount;

        private CheckoutFixture(
                Customer customer,
                CustomerTestContext customerContext,
                MerchantStore merchantStore,
                ShoppingCart cart,
                List<ProductAvailability> availabilities,
                List<Integer> quantities,
                String paymentAmount) {
            this.customer = customer;
            this.customerContext = customerContext;
            this.merchantStore = merchantStore;
            this.cart = cart;
            this.availabilities = availabilities;
            this.quantities = quantities;
            this.paymentAmount = paymentAmount;
        }
    }

    private static class CustomerTestContext {
        private final String email;
        private final HttpHeaders headers;

        private CustomerTestContext(String email, HttpHeaders headers) {
            this.email = email;
            this.headers = headers;
        }

        private String getEmail() {
            return email;
        }

        private HttpHeaders getHeaders() {
            return headers;
        }
    }
    
    
    private static class FakePaymentModule implements PaymentModule {

        private int authorizeCalls;
        private int authorizeAndCaptureCalls;
        private int captureCalls;

        private PaymentOutcome paymentOutcome = PaymentOutcome.SUCCESS;

        void setPaymentOutcome(PaymentOutcome paymentOutcome) {
            this.paymentOutcome = paymentOutcome;
        }
        private void simulatePaymentOutcome() throws IntegrationException {

            if (paymentOutcome == PaymentOutcome.PAYMENT_DECLINED) {

                IntegrationException exception =
                        new IntegrationException("Payment declined");

                exception.setExceptionType(
                        ServiceException.EXCEPTION_PAYMENT_DECLINED);

                exception.setErrorCode(
                        IntegrationException.TRANSACTION_EXCEPTION);

                throw exception;
            }

            if (paymentOutcome == PaymentOutcome.UNKNOWN_OUTCOME) {

                throw new IntegrationException(
                        "Gateway timeout: payment outcome unknown");
            }
        }
        
        @Override
        public void validateModuleConfiguration(
                IntegrationConfiguration configuration,
                MerchantStore store) throws IntegrationException {
            // No external configuration required.
        }

        @Override
        public Transaction initTransaction(
                MerchantStore store,
                Customer customer,
                BigDecimal amount,
                Payment payment,
                IntegrationConfiguration configuration,
                IntegrationModule module) throws IntegrationException {

            return createTransaction(amount, TransactionType.INIT, payment);
        }

        @Override
        public Transaction authorize(
                MerchantStore store,
                Customer customer,
                List<ShoppingCartItem> items,
                BigDecimal amount,
                Payment payment,
                IntegrationConfiguration configuration,
                IntegrationModule module) throws IntegrationException {

            authorizeCalls++;

            Transaction transaction = createTransaction(
                    amount,
                    TransactionType.AUTHORIZE,
                    payment);

            Map<String, String> details = new HashMap<>();
            details.put("authorizationId", "fake-authorization-123");

            transaction.setTransactionDetails(details);

            return transaction;
        }

        @Override
        public Transaction authorizeAndCapture(
                MerchantStore store,
                Customer customer,
                List<ShoppingCartItem> items,
                BigDecimal amount,
                Payment payment,
                IntegrationConfiguration configuration,
                IntegrationModule module) throws IntegrationException {

           

            authorizeAndCaptureCalls++;

            simulatePaymentOutcome();

            return createTransaction(
                    amount,
                    TransactionType.AUTHORIZECAPTURE,
                    payment);
            
        }

        @Override
        public Transaction capture(
                MerchantStore store,
                Customer customer,
                Order order,
                Transaction capturableTransaction,
                IntegrationConfiguration configuration,
                IntegrationModule module) throws IntegrationException {

            captureCalls++;

            Transaction transaction = new Transaction();
            transaction.setAmount(capturableTransaction.getAmount());
            transaction.setTransactionDate(new Date());
            transaction.setTransactionType(TransactionType.CAPTURE);
            transaction.setPaymentType(capturableTransaction.getPaymentType());

            return transaction;
        }

        @Override
        public Transaction refund(
                boolean partial,
                MerchantStore store,
                Transaction transaction,
                Order order,
                BigDecimal amount,
                IntegrationConfiguration configuration,
                IntegrationModule module) throws IntegrationException {

            return createTransaction(
                    amount,
                    TransactionType.REFUND,
                    null);
        }

        private Transaction createTransaction(
                BigDecimal amount,
                TransactionType transactionType,
                Payment payment) {

            Transaction transaction = new Transaction();

            transaction.setAmount(amount);
            transaction.setTransactionDate(new Date());
            transaction.setTransactionType(transactionType);

            if (payment != null) {
                transaction.setPaymentType(payment.getPaymentType());
            }

            return transaction;
        }

        int getAuthorizeCalls() {
            return authorizeCalls;
        }

        int getAuthorizeAndCaptureCalls() {
            return authorizeAndCaptureCalls;
        }

        int getCaptureCalls() {
            return captureCalls;
        }
    }
}
