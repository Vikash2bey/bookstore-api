package com.bookstore.service.payment.adapter;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.service.payment.provider.CardPaymentGateway;
import org.springframework.stereotype.Component;

@Component
public class VisaPaymentAdapter extends CardPaymentAdapter {

    public VisaPaymentAdapter(CardPaymentGateway gateway) {
        super(gateway);
    }

    @Override
    public PaymentMethod getPaymentMethod() {
        return PaymentMethod.VISA;
    }
}
