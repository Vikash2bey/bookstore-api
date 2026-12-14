package com.bookstore.service.payment.adapter;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.service.payment.provider.CardPaymentGateway;
import com.bookstore.service.payment.PaymentGateway;
import com.bookstore.service.payment.PaymentResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@RequiredArgsConstructor
public class CardPaymentAdapter implements PaymentGateway {

    private final CardPaymentGateway cardPaymentGateway;

    @Override
    public PaymentMethod getPaymentMethod() {
        return PaymentMethod.CARD;
    }

    @Override
    public PaymentResult pay(BigDecimal amount) {
        return cardPaymentGateway.charge(amount);
    }

    @Override
    public void refund(String transactionId, BigDecimal amount) {
        cardPaymentGateway.refund(transactionId, amount);
    }
}
