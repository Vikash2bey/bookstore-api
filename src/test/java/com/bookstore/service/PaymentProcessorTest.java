package com.bookstore.service;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.common.exception.PaymentFailedException;
import com.bookstore.service.payment.PaymentGateway;
import com.bookstore.service.payment.PaymentGatewayFactory;
import com.bookstore.service.payment.PaymentProcessor;
import com.bookstore.service.payment.PaymentResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentProcessorTest {

    @Test
    void returnsGatewayTransactionIdAndSupportsRefund() {
        PaymentGateway adapter = mock(PaymentGateway.class);
        when(adapter.getPaymentMethod()).thenReturn(PaymentMethod.VISA);
        when(adapter.pay(new BigDecimal("12.00"), "attempt-123"))
                .thenReturn(new PaymentResult(true, "Payment successful", "txn-123"));
        PaymentProcessor processor = new PaymentProcessor(new PaymentGatewayFactory(List.of(adapter)));

        assertThat(processor.process(PaymentMethod.VISA, new BigDecimal("12.00"), "attempt-123")).isEqualTo("txn-123");
        processor.refund(PaymentMethod.VISA, "txn-123", new BigDecimal("12.00"));

        verify(adapter).refund("txn-123", new BigDecimal("12.00"));
    }

    @Test
    void rejectsUnsuccessfulGatewayResult() {
        PaymentGateway adapter = mock(PaymentGateway.class);
        when(adapter.getPaymentMethod()).thenReturn(PaymentMethod.VISA);
        when(adapter.pay(new BigDecimal("12.00"), "attempt-123"))
                .thenReturn(new PaymentResult(false, "Card declined", null));
        PaymentProcessor processor = new PaymentProcessor(new PaymentGatewayFactory(List.of(adapter)));

        assertThatThrownBy(() -> processor.process(PaymentMethod.VISA, new BigDecimal("12.00"), "attempt-123"))
                .isInstanceOf(PaymentFailedException.class).hasMessage("Card declined");
    }

    @Test
    void missingTransactionIdIsAnUnknownOutcomeRatherThanDefinitiveDecline() {
        PaymentGateway adapter = mock(PaymentGateway.class);
        when(adapter.getPaymentMethod()).thenReturn(PaymentMethod.VISA);
        when(adapter.pay(new BigDecimal("12.00"), "attempt-123"))
                .thenReturn(new PaymentResult(true, "Charged", null));
        PaymentProcessor processor = new PaymentProcessor(new PaymentGatewayFactory(List.of(adapter)));

        assertThatThrownBy(() -> processor.process(PaymentMethod.VISA, new BigDecimal("12.00"), "attempt-123"))
                .isInstanceOf(IllegalStateException.class).isNotInstanceOf(PaymentFailedException.class);
    }
}
