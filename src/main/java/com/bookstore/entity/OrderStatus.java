package com.bookstore.entity;

public enum OrderStatus {
    CREATED,
    PAID,
    FAILED,
    PENDING_PAYMENT,
    PAYMENT_IN_PROGRESS,
    EXPIRED
}
