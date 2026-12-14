package com.bookstore.service.payment.provider;

import com.bookstore.service.payment.PaymentResult;

import java.math.BigDecimal;

public interface CardPaymentGateway {
    PaymentResult charge(BigDecimal amount);

    void refund(String transactionId, BigDecimal amount);
}
