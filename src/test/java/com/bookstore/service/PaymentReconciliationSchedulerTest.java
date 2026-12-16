package com.bookstore.service;

import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.repository.OrderRepository;
import com.bookstore.service.payment.PaymentReconciliationScheduler;
import com.bookstore.service.payment.PaymentReconciliationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentReconciliationSchedulerTest {

    @ParameterizedTest
    @ValueSource(strings = {"PT0S", "-PT1M"})
    void rejectsInvalidAttemptTimeouts(String timeout) {
        assertThatThrownBy(() -> new PaymentReconciliationScheduler(
                mock(OrderRepository.class), mock(PaymentReconciliationService.class), timeout))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMalformedAttemptTimeout() {
        assertThatThrownBy(() -> new PaymentReconciliationScheduler(
                mock(OrderRepository.class), mock(PaymentReconciliationService.class), "invalid"))
                .isInstanceOf(java.time.format.DateTimeParseException.class);
    }

    @Test
    void appliesConfiguredTimeoutAndContinuesAfterLookupFailureAcrossPages() {
        OrderRepository orders = mock(OrderRepository.class);
        PaymentReconciliationService reconciliation = mock(PaymentReconciliationService.class);
        List<Long> firstPage = LongStream.rangeClosed(1, 100).boxed().toList();
        LocalDateTime before = LocalDateTime.now().minusMinutes(7);
        when(orders.findPaymentReconciliationIds(eq(PaymentStatus.IN_PROGRESS),
                eq(PaymentStatus.RECONCILIATION_REQUIRED), any(), eq(0L), eq(PageRequest.of(0, 100))))
                .thenAnswer(invocation -> {
                    LocalDateTime cutoff = invocation.getArgument(2);
                    assertThat(cutoff).isBetween(before, LocalDateTime.now().minusMinutes(7));
                    return firstPage;
                });
        when(orders.findPaymentReconciliationIds(eq(PaymentStatus.IN_PROGRESS),
                eq(PaymentStatus.RECONCILIATION_REQUIRED), any(), eq(100L), eq(PageRequest.of(0, 100))))
                .thenReturn(List.of(101L));
        doThrow(new IllegalStateException("Provider unavailable")).when(reconciliation).reconcile(eq(1L), any());

        new PaymentReconciliationScheduler(orders, reconciliation, "PT7M").reconcilePayments();

        verify(reconciliation).reconcile(eq(100L), any());
        verify(reconciliation).reconcile(eq(101L), any());
    }
}
