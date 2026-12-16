package com.bookstore.service.payment;

import java.util.Objects;

public record PaymentLookup(Outcome outcome, String transactionId) {

    public PaymentLookup {
        Objects.requireNonNull(outcome, "Payment lookup outcome is required");
        if (outcome == Outcome.SUCCEEDED && (transactionId == null || transactionId.isBlank())) {
            throw new IllegalArgumentException("Successful payment lookup requires a transaction ID");
        }
    }

    public enum Outcome {
        SUCCEEDED,
        FAILED,
        UNKNOWN
    }
}
