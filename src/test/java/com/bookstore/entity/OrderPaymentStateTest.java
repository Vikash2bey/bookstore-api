package com.bookstore.entity;

import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.entity.exception.OrderStateException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderPaymentStateTest {

    @Test
    void startsAndConfirmsPaymentAtomically() {
        Order order = new Order();
        LocalDateTime started = LocalDateTime.now();
        order.startPayment(PaymentMethod.VISA, "attempt", started);

        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.IN_PROGRESS);
        assertThat(order.getPaymentAttemptId()).isEqualTo("attempt");
        assertThat(order.getPaymentMethod()).isEqualTo(PaymentMethod.VISA);
        assertThat(order.getPaymentStartedAt()).isEqualTo(started);
        order.requirePaymentReconciliation();
        order.confirmPayment("transaction");
        order.confirmPayment("transaction");

        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getPaymentTransactionId()).isEqualTo("transaction");
        assertThatThrownBy(() -> order.confirmPayment("another"))
                .isInstanceOf(OrderStateException.class);
        assertThat(order.getPaymentTransactionId()).isEqualTo("transaction");
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"PENDING", "FAILED", "EXPIRED", "REFUNDED", "REFUND_FAILED"})
    void cannotConfirmPaymentOutsideAnUnresolvedAttempt(PaymentStatus state) {
        Order order = Order.builder().paymentStatus(state).build();

        assertThatThrownBy(() -> order.confirmPayment("transaction")).isInstanceOf(OrderStateException.class);
        assertThat(order.getPaymentStatus()).isEqualTo(state);
        assertThat(order.getPaymentTransactionId()).isNull();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PLACED);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void invalidTransactionDoesNotPartiallyConfirmPayment(String transactionId) {
        Order order = startedOrder();

        assertThatThrownBy(() -> order.confirmPayment(transactionId)).isInstanceOf(IllegalArgumentException.class);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.IN_PROGRESS);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PLACED);
        assertThat(order.getPaymentTransactionId()).isNull();
    }

    @Test
    void invalidOrDuplicateStartPreservesAttemptMetadata() {
        Order order = new Order();
        assertThatThrownBy(() -> order.startPayment(PaymentMethod.VISA, " ", LocalDateTime.now()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> order.startPayment(null, "attempt", LocalDateTime.now()))
                .isInstanceOf(NullPointerException.class);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(order.getPaymentAttemptId()).isNull();

        order.startPayment(PaymentMethod.MASTER, "original", LocalDateTime.now());
        assertThatThrownBy(() -> order.startPayment(PaymentMethod.VISA, "replacement", LocalDateTime.now()))
                .isInstanceOf(OrderStateException.class);
        assertThat(order.getPaymentAttemptId()).isEqualTo("original");
        assertThat(order.getPaymentMethod()).isEqualTo(PaymentMethod.MASTER);
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"FAILED", "REFUNDED", "REFUND_FAILED"})
    void releasingPaymentCancelsOrderAndCannotBeRepeated(PaymentStatus outcome) {
        Order order = startedOrder();
        order.requirePaymentReconciliation();
        order.releasePayment(outcome);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getPaymentStatus()).isEqualTo(outcome);
        assertThatThrownBy(() -> order.releasePayment(outcome)).isInstanceOf(OrderStateException.class);
        assertThatThrownBy(() -> order.confirmPayment("transaction")).isInstanceOf(OrderStateException.class);
    }

    @Test
    void invalidReleaseDoesNotMutateOrder() {
        Order order = startedOrder();
        assertThatThrownBy(() -> order.releasePayment(PaymentStatus.PAID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.IN_PROGRESS);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PLACED);
    }

    @Test
    void onlyOverduePendingReservationCanExpire() {
        LocalDateTime now = LocalDateTime.now();
        Order pending = new Order();
        assertThatThrownBy(() -> pending.expireReservation(now, now.plusSeconds(1)))
                .isInstanceOf(OrderStateException.class);
        pending.expireReservation(now, now);
        assertThat(pending.getPaymentStatus()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(pending.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThatThrownBy(() -> startedOrder().expireReservation(now, now.minusSeconds(1)))
                .isInstanceOf(OrderStateException.class);
    }

    @Test
    void paidOrdersCannotBeReleasedReconciledOrModified() {
        Order order = startedOrder();
        order.confirmPayment("transaction");

        assertThatThrownBy(() -> order.releasePayment(PaymentStatus.FAILED)).isInstanceOf(OrderStateException.class);
        assertThatThrownBy(order::requirePaymentReconciliation).isInstanceOf(OrderStateException.class);
        assertThatThrownBy(() -> order.addItem(new Book(), 1)).isInstanceOf(OrderStateException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void orderDoesNotExposeBusinessPropertySetters() {
        assertThat(Arrays.stream(Order.class.getDeclaredMethods()).map(method -> method.getName()))
                .noneMatch(name -> name.startsWith("set"));
    }

    private Order startedOrder() {
        Order order = new Order();
        order.startPayment(PaymentMethod.VISA, "attempt", LocalDateTime.now());
        return order;
    }
}
