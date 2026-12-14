package com.bookstore.service;

import com.bookstore.entity.Order;
import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.service.order.OrderReservation;
import com.bookstore.service.order.OrderStockRestorationService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class OrderReservationTest {

    private final OrderStockRestorationService stock = mock(OrderStockRestorationService.class);
    private final OrderReservation reservation = new OrderReservation("PT15M", stock);

    @Test
    void overduePendingOrderExpiresAndRestoresStock() {
        Order order = order(PaymentStatus.PENDING, LocalDateTime.now().minusSeconds(1));

        assertThat(reservation.expireIfDue(order)).isTrue();
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(stock).restore(order);
    }

    @Test
    void unexpiredOrPaidOrdersDoNotRestoreStock() {
        Order pending = order(PaymentStatus.PENDING, LocalDateTime.now().plusMinutes(1));
        Order paid = order(PaymentStatus.PAID, LocalDateTime.now().minusMinutes(1));

        assertThat(reservation.expireIfDue(pending)).isFalse();
        assertThat(reservation.expireIfDue(paid)).isFalse();
        verifyNoInteractions(stock);
    }

    @Test
    void legacyOrderUsesCreationTimeAndConfiguredDuration() {
        Order order = order(PaymentStatus.PENDING, null);
        order.setCreatedAt(LocalDateTime.now().minusMinutes(16));

        assertThat(reservation.expireIfDue(order)).isTrue();
        verify(stock).restore(order);
    }

    @Test
    void reservationDurationMustBePositive() {
        assertThatThrownBy(() -> new OrderReservation("PT0S", stock))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Order order(PaymentStatus paymentStatus, LocalDateTime expiry) {
        Order order = new Order();
        order.setPaymentStatus(paymentStatus);
        order.setExpiresAt(expiry);
        return order;
    }
}
