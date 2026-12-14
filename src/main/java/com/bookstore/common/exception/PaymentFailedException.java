package com.bookstore.common.exception;

public class PaymentFailedException extends BadRequestException {
    public PaymentFailedException(String message) {
        super(message);
    }
}
