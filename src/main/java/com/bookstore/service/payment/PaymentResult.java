package com.bookstore.service.payment;

public record PaymentResult(boolean successful, String message, String transactionId) {
}
