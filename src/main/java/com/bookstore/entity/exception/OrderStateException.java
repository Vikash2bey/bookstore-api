package com.bookstore.entity.exception;

public class OrderStateException extends IllegalStateException {

    public OrderStateException(String message) {
        super(message);
    }
}
