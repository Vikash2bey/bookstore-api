package com.bookstore.service.payment;

import com.bookstore.common.constants.PaymentMethod;

import java.math.BigDecimal;

public interface PaymentGateway {
    PaymentMethod getPaymentMethod();
    PaymentResult pay(BigDecimal amount);
    void refund(String transactionId, BigDecimal amount);
}
