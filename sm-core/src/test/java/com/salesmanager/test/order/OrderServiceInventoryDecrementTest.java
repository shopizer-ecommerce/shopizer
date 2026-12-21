package com.salesmanager.test.order;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import org.springframework.test.util.ReflectionTestUtils;

import com.salesmanager.core.business.exception.ServiceException;
import com.salesmanager.core.business.repositories.order.OrderRepository;
import com.salesmanager.core.business.services.catalog.product.ProductService;
import com.salesmanager.core.business.services.customer.CustomerService;
import com.salesmanager.core.business.services.order.OrderServiceImpl;
import com.salesmanager.core.business.services.payments.PaymentService;

import com.salesmanager.core.model.catalog.product.Product;
import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.customer.Customer;
import com.salesmanager.core.model.merchant.MerchantStore;
import com.salesmanager.core.model.order.Order;
import com.salesmanager.core.model.order.OrderTotalSummary;
import com.salesmanager.core.model.order.orderproduct.OrderProduct;
import com.salesmanager.core.model.order.orderstatus.OrderStatus;
import com.salesmanager.core.model.payments.Payment;
import com.salesmanager.core.model.payments.Transaction;
import com.salesmanager.core.model.shoppingcart.ShoppingCartItem;


@RunWith(MockitoJUnitRunner.class)
public class OrderServiceInventoryDecrementTest {

    private OrderServiceImpl orderService;

    // Dependencies required by the service
    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ProductService productService;

    @Mock
    private PaymentService paymentService;

    @Mock
    private CustomerService customerService;

    // Test data
    private MerchantStore store;
    private Customer customer;
    private Product product;
    private ProductAvailability availability;
    private Order order;
    private OrderProduct orderProduct;
    private Payment payment;

    private static final Long PRODUCT_ID = 1000L;
    private static final Long ORDER_PRODUCT_ID = 2000L;

    private static final String PRODUCT_SKU = "TEST-SKU";

    private static final Integer INITIAL_STOCK = 10;
    private static final Integer ORDER_QUANTITY = 2;


    @Before
    public void setUp() throws Exception {

        // 1. Instantiate the REAL service implementation
        orderService = new OrderServiceImpl(orderRepository);

        // 2. Inject mocked dependencies
        ReflectionTestUtils.setField(
            orderService, "productService", productService
        );

        ReflectionTestUtils.setField(
            orderService, "paymentService", paymentService
        );

        ReflectionTestUtils.setField(
            orderService, "customerService", customerService
        );

        // 3. Prepare test data
        createTestData();

        // 4. Mock payment processing
        // Return null transaction so no transaction persistence is required.
        when(paymentService.processPayment(
            any(Customer.class),
            any(MerchantStore.class),
            any(Payment.class),
            anyList(),
            any(Order.class)
        )).thenReturn(null);
    }


    private void createTestData() {

        // ----------------------------------------
        // STORE
        // ----------------------------------------

        store = new MerchantStore();


        // ----------------------------------------
        // CUSTOMER
        // ----------------------------------------

        customer = new Customer();
        customer.setId(500L);


        // ----------------------------------------
        // PRODUCT
        // ----------------------------------------

        product = new Product();

        product.setId(PRODUCT_ID);
        product.setSku(PRODUCT_SKU);
        product.setMerchantStore(store);


        // ----------------------------------------
        // PRODUCT AVAILABILITY
        // ----------------------------------------

        availability = new ProductAvailability();

        availability.setProduct(product);
        availability.setProductQuantity(INITIAL_STOCK);

        product.getAvailabilities().add(availability);


        // ----------------------------------------
        // ORDER PRODUCT
        // ----------------------------------------

        orderProduct = new OrderProduct();

        orderProduct.setId(ORDER_PRODUCT_ID);
        orderProduct.setSku(PRODUCT_SKU);
        orderProduct.setProductName("Test Product");
        orderProduct.setProductQuantity(ORDER_QUANTITY);


        // ----------------------------------------
        // ORDER
        // ----------------------------------------

        order = new Order();

        order.setMerchant(store);
        order.setCustomerId(customer.getId());
        order.setStatus(OrderStatus.ORDERED);

        order.setOrderProducts(new HashSet<OrderProduct>());

        order.getOrderProducts().add(orderProduct);

        orderProduct.setOrder(order);


        // ----------------------------------------
        // PAYMENT
        // ----------------------------------------

        payment = new Payment();

    }


    /**
     * BASELINE TEST
     *
     * Expected current implementation:
     *
     * productService.getById(orderProduct.getId())
     *
     * Since:
     *
     * Product ID       = 1000
     * OrderProduct ID  = 2000
     *
     * getById(2000) returns null.
     *
     * OrderServiceImpl consequently throws an inventory mismatch exception.
     */
    @Test
    public void shouldLookupProductUsingSkuAndMerchantStore()
            throws Exception {

        // Arrange
        List<ShoppingCartItem> items = new ArrayList<>();
        items.add(org.mockito.Mockito.mock(ShoppingCartItem.class));

        when(productService.getBySku(PRODUCT_SKU, store))
                .thenReturn(product);

        // Act
        orderService.processOrder(
                order,
                customer,
                items,
                new OrderTotalSummary(),
                payment,
                store
        );

        // Assert 1: Product must be retrieved using SKU and merchant store.
        verify(productService).getBySku(PRODUCT_SKU, store);

        // Assert 2: OrderProduct ID must not be used as Product ID.
        verify(productService, never()).getById(ORDER_PRODUCT_ID);

        // Assert 3: Product ID lookup must not be used either.
        verify(productService, never()).getById(PRODUCT_ID);

        // Assert 4: Inventory must decrease from 10 to 8.
        assertEquals(
                Integer.valueOf(8),
                availability.getProductQuantity()
        );

        // Assert 5: Product must be updated.
        verify(productService).update(product);
    }

    /**
     * DATA SANITY TEST
     *
     * Confirms that the test data represents two different entity identities
     * sharing the same SKU.
     */
    @Test
    public void shouldHaveDifferentProductAndOrderProductIds() {

        assertEquals(
            PRODUCT_ID,
            product.getId()
        );

        assertEquals(
            ORDER_PRODUCT_ID,
            orderProduct.getId()
        );

        assertEquals(
            PRODUCT_SKU,
            product.getSku()
        );

        assertEquals(
            PRODUCT_SKU,
            orderProduct.getSku()
        );

    }

}