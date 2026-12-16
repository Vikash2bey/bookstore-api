package com.bookstore.service.payment.adapter;

import com.bookstore.service.payment.provider.CardPaymentGateway;
import com.bookstore.service.payment.PaymentGateway;
import com.bookstore.service.payment.PaymentResult;
import com.bookstore.service.payment.PaymentLookup;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;

@RequiredArgsConstructor
public abstract class CardPaymentAdapter implements PaymentGateway {

    private final CardPaymentGateway cardPaymentGateway;

    @Override
    public PaymentResult pay(BigDecimal amount, String attemptId) {
        return cardPaymentGateway.charge(amount, attemptId, getPaymentMethod());
    }

    @Override
    public PaymentLookup lookup(String attemptId) {
        return cardPaymentGateway.lookup(attemptId);
    }

    @Override
    public void refund(String transactionId, BigDecimal amount) {
        cardPaymentGateway.refund(transactionId, amount);
    }
}
