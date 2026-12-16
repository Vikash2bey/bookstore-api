package com.bookstore.service.payment.adapter;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.service.payment.provider.CardPaymentGateway;
import org.springframework.stereotype.Component;

@Component
public class MasterPaymentAdapter extends CardPaymentAdapter {

    public MasterPaymentAdapter(CardPaymentGateway gateway) {
        super(gateway);
    }

    @Override
    public PaymentMethod getPaymentMethod() {
        return PaymentMethod.MASTER;
    }
}
