//
//package com.salesmanager.test.inventory.reservation;
//
//import static org.junit.Assert.assertEquals;
//import static org.junit.Assert.assertNotNull;
//import static org.junit.Assert.assertTrue;
//
//import static org.mockito.ArgumentMatchers.any;
//import static org.mockito.Mockito.verify;
//import static org.mockito.Mockito.when;
//
//import java.util.Optional;
//
//import org.junit.Before;
//import org.junit.Test;
//import org.junit.runner.RunWith;
//
//import org.mockito.Mock;
//import org.mockito.junit.MockitoJUnitRunner;
//
//import com.salesmanager.core.business.repositories.catalog.product.availability.ProductAvailabilityRepository;
//import com.salesmanager.core.business.repositories.inventory.reservation.InventoryReservationRepository;
//import com.salesmanager.core.business.services.inventory.reservation.InventoryReservationServiceImpl;
//
//import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
//import com.salesmanager.core.model.inventory.reservation.InventoryReservation;
//import com.salesmanager.core.model.inventory.reservation.ReservationStatus;
//
//
//@RunWith(MockitoJUnitRunner.class)
//public class InventoryReservationServiceTest {
//
//    private InventoryReservationServiceImpl reservationService;
//
//    // ----------------------------------------
//    // MOCK DEPENDENCIES
//    // ----------------------------------------
//
//    @Mock
//    private ProductAvailabilityRepository productAvailabilityRepository;
//
//    @Mock
//    private InventoryReservationRepository reservationRepository;
//
//
//    // ----------------------------------------
//    // TEST DATA
//    // ----------------------------------------
//
//    private ProductAvailability availability;
//
//    private static final Long AVAILABILITY_ID = 1000L;
//
//    private static final Integer INITIAL_STOCK = 10;
//
//    private static final Long EXISTING_RESERVED_QUANTITY = 2L;
//
//    private static final Integer REQUESTED_QUANTITY = 3;
//
//    private static final Integer EXPECTED_AVAILABLE_QUANTITY = 5;
//
//    private static final String IDEMPOTENCY_KEY = "checkout-test-001";
//
//
//    // ----------------------------------------
//    // SETUP
//    // ----------------------------------------
//
//    @Before
//    public void setUp() {
//
//        // Instantiate the REAL service implementation.
//        reservationService = new InventoryReservationServiceImpl(
//            productAvailabilityRepository,
//            reservationRepository
//        );
//
//        createTestData();
//
//        // Return the inventory record when the service requests a lock.
//        when(productAvailabilityRepository.findByIdForUpdate(AVAILABILITY_ID))
//            .thenReturn(Optional.of(availability));
//
//        // Two units are already actively reserved.
//        when(reservationRepository.sumActiveReservedQuantity(AVAILABILITY_ID))
//            .thenReturn(EXISTING_RESERVED_QUANTITY);
//
//        // Simulate saving the reservation.
//        when(reservationRepository.save(any(InventoryReservation.class)))
//            .thenAnswer(invocation -> invocation.getArgument(0));
//    }
//
//
//    // ----------------------------------------
//    // TEST DATA CREATION
//    // ----------------------------------------
//
//    private void createTestData() {
//
//        availability = new ProductAvailability();
//
//        availability.setProductQuantity(INITIAL_STOCK);
//
//    }
//
//
//    // ----------------------------------------
//    // AC-01
//    // ----------------------------------------
//
//    /**
//     * AC-01: Reserve available inventory.
//     *
//     * GIVEN:
//     * Physical stock = 10
//     * Existing active reservations = 2
//     * Requested quantity = 3
//     *
//     * WHEN:
//     * A customer requests a reservation for 3 units.
//     *
//     * THEN:
//     * Reservation should be created successfully.
//     * Reservation status should be ACTIVE.
//     * Reserved quantity should be 3.
//     * Physical stock should remain 10.
//     * Remaining available stock should be 5.
//     */
//
//    @Test
//    public void shouldReserveInventoryWhenSufficientStockExists()
//        throws Exception {
//
//        // ----------------------------------------
//        // ARRANGE
//        // ----------------------------------------
//
//        Integer expectedAvailableBeforeReservation =
//            INITIAL_STOCK - EXISTING_RESERVED_QUANTITY.intValue();
//
//        assertEquals(
//            Integer.valueOf(8),
//            expectedAvailableBeforeReservation
//        );
//
//
//        // ----------------------------------------
//        // ACT
//        // ----------------------------------------
//
//        InventoryReservation reservation = reservationService.reserve(
//            AVAILABILITY_ID,
//            REQUESTED_QUANTITY,
//            IDEMPOTENCY_KEY
//        );
//
//
//        // ----------------------------------------
//        // ASSERT: RESERVATION CREATED
//        // ----------------------------------------
//
//        assertNotNull(
//            "Reservation should be created",
//            reservation
//        );
//
//
//        // ----------------------------------------
//        // ASSERT: RESERVATION QUANTITY
//        // ----------------------------------------
//
//        assertEquals(
//            REQUESTED_QUANTITY,
//            reservation.getReservedQuantity()
//        );
//
//
//        // ----------------------------------------
//        // ASSERT: RESERVATION STATUS
//        // ----------------------------------------
//
//        assertEquals(
//            ReservationStatus.ACTIVE,
//            reservation.getStatus()
//        );
//
//
//        // ----------------------------------------
//        // ASSERT: PHYSICAL STOCK UNCHANGED
//        // ----------------------------------------
//
//        assertEquals(
//            "Physical stock must not decrease during reservation",
//            INITIAL_STOCK,
//            availability.getProductQuantity()
//        );
//
//
//        // ----------------------------------------
//        // ASSERT: REMAINING AVAILABLE STOCK
//        // ----------------------------------------
//
//        Integer remainingAvailableQuantity =
//            INITIAL_STOCK
//            - EXISTING_RESERVED_QUANTITY.intValue()
//            - reservation.getReservedQuantity();
//
//        assertEquals(
//            Integer.valueOf(EXPECTED_AVAILABLE_QUANTITY),
//            remainingAvailableQuantity
//        );
//
//
//        // ----------------------------------------
//        // ASSERT: REPOSITORY INTERACTIONS
//        // ----------------------------------------
//
//        verify(productAvailabilityRepository)
//            .findByIdForUpdate(AVAILABILITY_ID);
//
//        verify(reservationRepository)
//            .sumActiveReservedQuantity(AVAILABILITY_ID);
//
//        verify(reservationRepository)
//            .save(any(InventoryReservation.class));
//
//    }
//
//}
