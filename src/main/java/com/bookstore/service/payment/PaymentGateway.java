package com.bookstore.service.payment;

import com.bookstore.common.constants.PaymentMethod;

import java.math.BigDecimal;

public interface PaymentGateway {
    PaymentMethod getPaymentMethod();
    // The provider must deduplicate charges by attemptId; unsuccessful results mean a definitive decline.
    PaymentResult pay(BigDecimal amount, String attemptId);
    // FAILED must be final: the attempt cannot subsequently charge the customer.
    PaymentLookup lookup(String attemptId);
    void refund(String transactionId, BigDecimal amount);
}
