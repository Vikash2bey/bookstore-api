package com.bookstore.service.payment.provider;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.service.payment.PaymentResult;
import com.bookstore.service.payment.PaymentLookup;

import java.math.BigDecimal;

public interface CardPaymentGateway {
    // Use attemptId as the provider's idempotency key and preserve it for durable status lookup.
    PaymentResult charge(BigDecimal amount, String attemptId, PaymentMethod method);

    // Missing, pending, and ambiguous attempts must return UNKNOWN, never FAILED.
    PaymentLookup lookup(String attemptId);

    void refund(String transactionId, BigDecimal amount);
}
