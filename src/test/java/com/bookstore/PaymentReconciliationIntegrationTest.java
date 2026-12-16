package com.bookstore;

import com.bookstore.common.constants.PaymentMethod;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import com.bookstore.entity.Book;
import com.bookstore.entity.Order;
import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.entity.User;
import com.bookstore.common.exception.ConflictException;
import com.bookstore.service.PaymentService;
import com.bookstore.service.order.OrderExpirationScheduler;
import com.bookstore.service.payment.PaymentResult;
import com.bookstore.service.payment.PaymentLookup;
import com.bookstore.service.payment.PaymentReconciliationScheduler;
import com.bookstore.service.payment.PaymentTransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentReconciliationIntegrationTest extends IntegrationTestSupport {

    @Autowired
    PaymentService paymentService;

    @Autowired
    OrderExpirationScheduler orderExpirationScheduler;

    @Autowired
    PaymentReconciliationScheduler paymentReconciliationScheduler;

    @Autowired
    PaymentTransactionService paymentTransactions;

    @ParameterizedTest
    @EnumSource(PaymentMethod.class)
    void stalePaymentAfterCrashIsConfirmedUsingPersistedAttemptWithoutAnotherCharge(PaymentMethod method) {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("crashed-payment@example.com", "Crash User"));
        Long orderId = createOrderForBook(user, book);
        var start = paymentTransactions.start(user.getId(), orderId, method.name());
        Order persisted = orderRepository.findById(orderId).orElseThrow();
        assertThat(persisted.getPaymentAttemptId()).isEqualTo(start.attemptId()).isNotBlank();
        assertThat(persisted.getPaymentMethod()).isEqualTo(start.method());
        agePaymentAttempt(orderId);
        when(cardPaymentGateway.lookup(start.attemptId())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new PaymentLookup(PaymentLookup.Outcome.SUCCEEDED, "recovered-transaction");
        });

        paymentReconciliationScheduler.reconcilePayments();
        paymentReconciliationScheduler.reconcilePayments();

        Order recovered = orderRepository.findById(orderId).orElseThrow();
        assertThat(recovered.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(recovered.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(recovered.getPaymentTransactionId()).isEqualTo("recovered-transaction");
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        assertThat(paymentService.payForOrder(user.getId(), orderId, "VISA").paymentStatus())
                .isEqualTo(PaymentStatus.PAID);
        verify(cardPaymentGateway, never()).charge(any(), any(), any());
        verify(cardPaymentGateway, times(1)).lookup(start.attemptId());
    }

    @Test
    void unknownPaymentOutcomeRetainsStockAndIsRetriedUntilProviderConfirmsFailure() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("unknown-recovery@example.com", "Unknown Recovery User"));
        Long orderId = createOrderForBook(user, book);
        var start = paymentTransactions.start(user.getId(), orderId, "VISA");
        agePaymentAttempt(orderId);
        setExpiry(orderId, LocalDateTime.now().minusMinutes(1));
        when(cardPaymentGateway.lookup(start.attemptId()))
                .thenReturn(new PaymentLookup(PaymentLookup.Outcome.UNKNOWN, null))
                .thenThrow(new IllegalStateException("Status lookup timeout"))
                .thenReturn(new PaymentLookup(PaymentLookup.Outcome.FAILED, null));

        paymentReconciliationScheduler.reconcilePayments();
        orderExpirationScheduler.expireOrders();
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.RECONCILIATION_REQUIRED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                .isInstanceOf(ConflictException.class);
        paymentReconciliationScheduler.reconcilePayments();
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        paymentReconciliationScheduler.reconcilePayments();
        paymentReconciliationScheduler.reconcilePayments();
        orderExpirationScheduler.expireOrders();

        Order recovered = orderRepository.findById(orderId).orElseThrow();
        assertThat(recovered.getPaymentStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(recovered.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(5);
        verify(cardPaymentGateway, times(3)).lookup(start.attemptId());
        verify(cardPaymentGateway, never()).charge(any(), any(), any());
    }

    @Test
    void recentInProgressPaymentIsNotReconciledBeforeTimeout() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("recent-payment@example.com", "Recent User"));
        Long orderId = createOrderForBook(user, book);
        paymentTransactions.start(user.getId(), orderId, "VISA");

        paymentReconciliationScheduler.reconcilePayments();

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.IN_PROGRESS);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        verify(cardPaymentGateway, never()).lookup(any());
    }

    @Test
    void gatewayTimeoutCanBeReconciledImmediatelyWhenProviderConfirmsCharge() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("charged-timeout@example.com", "Charged User"));
        Long orderId = createOrderForBook(user, book);
        when(cardPaymentGateway.charge(any(), any(), any())).thenAnswer(invocation -> {
            Order persisted = orderRepository.findById(orderId).orElseThrow();
            assertThat(persisted.getPaymentAttemptId()).isEqualTo(invocation.getArgument(1, String.class));
            assertThat(persisted.getPaymentStatus()).isEqualTo(PaymentStatus.IN_PROGRESS);
            throw new IllegalStateException("Charge response lost");
        });
        assertThatThrownBy(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"))
                .isInstanceOf(IllegalStateException.class);
        String attemptId = orderRepository.findById(orderId).orElseThrow().getPaymentAttemptId();
        when(cardPaymentGateway.lookup(attemptId))
                .thenReturn(new PaymentLookup(PaymentLookup.Outcome.SUCCEEDED, "charged-before-timeout"));

        paymentReconciliationScheduler.reconcilePayments();

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.PAID);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        verify(cardPaymentGateway, times(1)).charge(any(), eq(attemptId), any());
        verify(cardPaymentGateway, never()).refund(any(), any());
    }

    @Test
    void concurrentReconciliationReleasesStockOnlyOnce() throws Exception {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("reconcile-race@example.com", "Reconciliation Race User"));
        Long orderId = createOrderForBook(user, book);
        var start = paymentTransactions.start(user.getId(), orderId, "VISA");
        agePaymentAttempt(orderId);
        CountDownLatch lookups = new CountDownLatch(2);
        when(cardPaymentGateway.lookup(start.attemptId())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            lookups.countDown();
            assertThat(lookups.await(10, TimeUnit.SECONDS)).isTrue();
            return new PaymentLookup(PaymentLookup.Outcome.FAILED, null);
        });
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = executor.submit(() -> paymentReconciliationScheduler.reconcilePayments());
            Future<?> second = executor.submit(() -> paymentReconciliationScheduler.reconcilePayments());
            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.FAILED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(5);
        verify(cardPaymentGateway, times(2)).lookup(start.attemptId());
    }

    @Test
    void latePaymentCompletionDuringReconciliationDoesNotRefundOrReleaseStock() throws Exception {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("late-payment@example.com", "Late Payment User"));
        Long orderId = createOrderForBook(user, book);
        CountDownLatch charging = new CountDownLatch(1);
        CountDownLatch finishCharge = new CountDownLatch(1);
        when(cardPaymentGateway.charge(any(), any(), any())).thenAnswer(invocation -> {
            charging.countDown();
            assertThat(finishCharge.await(15, TimeUnit.SECONDS)).isTrue();
            return new PaymentResult(true, "Charged", "late-transaction");
        });
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> payment = executor.submit(() -> paymentService.payForOrder(user.getId(), orderId, "VISA"));
            assertThat(charging.await(5, TimeUnit.SECONDS)).isTrue();
            agePaymentAttempt(orderId);
            String attemptId = orderRepository.findById(orderId).orElseThrow().getPaymentAttemptId();
            when(cardPaymentGateway.lookup(attemptId))
                    .thenReturn(new PaymentLookup(PaymentLookup.Outcome.SUCCEEDED, "late-transaction"));
            paymentReconciliationScheduler.reconcilePayments();
            finishCharge.countDown();
            payment.get(15, TimeUnit.SECONDS);
        } finally {
            finishCharge.countDown();
            executor.shutdownNow();
        }

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.PAID);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        verify(cardPaymentGateway, times(1)).charge(any(), any(), any());
        verify(cardPaymentGateway, never()).refund(any(), any());
    }

    @Test
    void legacyInProgressPaymentWithoutReferenceRequiresInvestigationAndKeepsStock() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("legacy-attempt@example.com", "Legacy Attempt User"));
        Long orderId = createOrderForBook(user, book);
        jdbcTemplate.update("UPDATE \"orders\" SET \"payment_status\" = ?, \"payment_started_at\" = ? WHERE \"id\" = ?",
                PaymentStatus.IN_PROGRESS.name(), LocalDateTime.now().minusMinutes(10), orderId);

        paymentReconciliationScheduler.reconcilePayments();

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.RECONCILIATION_REQUIRED);
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        verify(cardPaymentGateway, never()).lookup(any());
    }

    @Test
    void lateCompletionCanConfirmAnUnresolvedAttemptAfterTimeout() {
        Book book = createReservationBook();
        User user = userRepository.save(createUser("late-unresolved@example.com", "Late Unresolved User"));
        Long orderId = createOrderForBook(user, book);
        var start = paymentTransactions.start(user.getId(), orderId, "VISA");
        agePaymentAttempt(orderId);
        when(cardPaymentGateway.lookup(start.attemptId()))
                .thenReturn(new PaymentLookup(PaymentLookup.Outcome.UNKNOWN, null));
        paymentReconciliationScheduler.reconcilePayments();

        assertThat(paymentTransactions.complete(user.getId(), orderId, "late-success").paymentStatus())
                .isEqualTo(PaymentStatus.PAID);
        assertThat(paymentTransactions.complete(user.getId(), orderId, "late-success").paymentStatus())
                .isEqualTo(PaymentStatus.PAID);
        paymentReconciliationScheduler.reconcilePayments();

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentTransactionId())
                .isEqualTo("late-success");
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(4);
        verify(cardPaymentGateway, times(1)).lookup(start.attemptId());
    }

    private void agePaymentAttempt(Long orderId) {
        jdbcTemplate.update("UPDATE \"orders\" SET \"payment_started_at\" = ? WHERE \"id\" = ?",
                LocalDateTime.now().minusMinutes(10), orderId);
    }
}
