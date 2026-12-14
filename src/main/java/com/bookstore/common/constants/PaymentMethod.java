package com.bookstore.common.constants;

import com.bookstore.common.exception.BadRequestException;

import java.util.Locale;

public enum PaymentMethod {
    CARD;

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
