package com.salesmanager.test.shop.integration.order;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import org.junit.Test;
import org.mockito.Mockito;

import com.salesmanager.core.business.services.inventory.reservation.ReservationService;
import com.salesmanager.shop.store.controller.order.InventoryReservationExpiryJob;

public class InventoryReservationExpiryJobTest {

    @Test
    public void shouldInvokeReservationExpiryService() throws Exception {
        ReservationService reservationService = Mockito.mock(ReservationService.class);
        InventoryReservationExpiryJob job =
                new InventoryReservationExpiryJob(reservationService);

        job.expireReservations();

        verify(reservationService).expireReservations();
        verifyNoMoreInteractions(reservationService);
    }

    @Test
    public void shouldContainServiceFailureSoSchedulingContinues() throws Exception {
        ReservationService reservationService = Mockito.mock(ReservationService.class);
        doThrow(new RuntimeException("database unavailable"))
                .when(reservationService).expireReservations();
        InventoryReservationExpiryJob job =
                new InventoryReservationExpiryJob(reservationService);

        job.expireReservations();

        verify(reservationService).expireReservations();
    }
}
