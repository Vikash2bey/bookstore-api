package com.bookstore.service.payment;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.common.exception.BadRequestException;

import java.util.Locale;

public final class PaymentMethodParser {

    private PaymentMethodParser() {
    }

    public static PaymentMethod parse(String value) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException("Payment method is required");
        }
        try {
            return PaymentMethod.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Unsupported payment method: " + value);
        }
    }
}
