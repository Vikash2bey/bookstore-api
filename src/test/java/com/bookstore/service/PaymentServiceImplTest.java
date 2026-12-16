package com.bookstore.service;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.common.exception.BadRequestException;
import com.bookstore.common.exception.PaymentFailedException;
import com.bookstore.dto.OrderDto;
import com.bookstore.service.impl.PaymentServiceImpl;
import com.bookstore.service.payment.PaymentProcessor;
import com.bookstore.service.payment.PaymentTransactionService;
import com.bookstore.service.payment.PaymentTransactionService.PaymentStart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

    @Mock private PaymentTransactionService transactions;
    @Mock private PaymentProcessor processor;
    private PaymentServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PaymentServiceImpl(transactions, processor);
    }

    @Test
    void successfulPaymentConfirmsOrderUsingTransientTransactionId() {
        OrderDto result = org.mockito.Mockito.mock(OrderDto.class);
        when(transactions.start(1L, 2L, "VISA")).thenReturn(paymentStart());
        when(processor.process(PaymentMethod.VISA, amount(), "attempt-123")).thenReturn("transaction-123");
        when(transactions.complete(1L, 2L, "transaction-123")).thenReturn(result);

        assertThat(service.payForOrder(1L, 2L, "VISA")).isSameAs(result);
        verify(processor, never()).refund(PaymentMethod.VISA, "transaction-123", amount());
        verify(transactions, never()).release(1L, 2L, PaymentStatus.FAILED, null);
    }

    @Test
    void failedPaymentReleasesOrderAndPreservesOriginalFailure() {
        when(transactions.start(1L, 2L, "VISA")).thenReturn(paymentStart());
        when(processor.process(PaymentMethod.VISA, amount(), "attempt-123"))
                .thenThrow(new PaymentFailedException("Payment rejected"));

        assertThatThrownBy(() -> service.payForOrder(1L, 2L, "VISA"))
                .isInstanceOf(PaymentFailedException.class).hasMessage("Payment rejected");
        verify(transactions).release(1L, 2L, PaymentStatus.FAILED, "Payment rejected");
        verify(transactions, never()).complete(1L, 2L, "transaction-123");
    }

    @Test
    void invalidPaymentMethodDoesNotStartAttemptOrCallGateway() {
        when(transactions.start(1L, 2L, "WIRE"))
                .thenThrow(new BadRequestException("Unsupported payment method: WIRE"));

        assertThatThrownBy(() -> service.payForOrder(1L, 2L, "WIRE"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Unsupported payment method: WIRE");
        verify(transactions, never()).release(1L, 2L, PaymentStatus.FAILED, "Unsupported payment method: WIRE");
        verifyNoInteractions(processor);
    }

    @Test
    void confirmationFailureRequiresReconciliationWithoutRefundOrStockRelease() {
        RuntimeException confirmationFailure = new IllegalStateException("Could not confirm");
        when(transactions.start(1L, 2L, "VISA")).thenReturn(paymentStart());
        when(processor.process(PaymentMethod.VISA, amount(), "attempt-123")).thenReturn("transaction-123");
        when(transactions.complete(1L, 2L, "transaction-123")).thenThrow(confirmationFailure);

        assertThatThrownBy(() -> service.payForOrder(1L, 2L, "VISA"))
                .isSameAs(confirmationFailure);
        verify(transactions).requireReconciliation(1L, 2L);
        verify(processor, never()).refund(PaymentMethod.VISA, "transaction-123", amount());
        verify(transactions, never()).release(1L, 2L, PaymentStatus.REFUNDED, null);
    }

    @Test
    void unknownGatewayFailurePreservesOriginalErrorWhenMarkingReconciliationFails() {
        RuntimeException timeout = new IllegalStateException("Provider timeout");
        RuntimeException databaseFailure = new IllegalStateException("Database unavailable");
        when(transactions.start(1L, 2L, "VISA")).thenReturn(paymentStart());
        when(processor.process(PaymentMethod.VISA, amount(), "attempt-123")).thenThrow(timeout);
        org.mockito.Mockito.doThrow(databaseFailure).when(transactions).requireReconciliation(1L, 2L);

        assertThatThrownBy(() -> service.payForOrder(1L, 2L, "VISA"))
                .isSameAs(timeout);
        verify(transactions, never()).release(1L, 2L, PaymentStatus.FAILED, "Provider timeout");
        assertThat(timeout.getSuppressed()).contains(databaseFailure);
    }

    @Test
    void alreadyPaidOrderIsReturnedWithoutCallingPaymentGateway() {
        OrderDto result = org.mockito.Mockito.mock(OrderDto.class);
        when(transactions.start(1L, 2L, "VISA")).thenReturn(new PaymentStart(true, result, null, null, null));

        assertThat(service.payForOrder(1L, 2L, "VISA")).isSameAs(result);
        verifyNoInteractions(processor);
        verify(transactions, never()).complete(1L, 2L, "transaction-123");
    }

    private PaymentStart paymentStart() {
        return new PaymentStart(false, null, amount(), "attempt-123", PaymentMethod.VISA);
    }

    private BigDecimal amount() {
        return new BigDecimal("12.00");
    }
}
