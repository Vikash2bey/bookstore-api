package com.bookstore.service.payment;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PaymentReconciliationService {

    private final PaymentTransactionService transactions;
    private final PaymentProcessor processor;

    @Transactional(propagation = Propagation.NEVER)
    public void reconcile(Long orderId, LocalDateTime cutoff) {
        var attempt = transactions.prepareReconciliation(orderId, cutoff);
        if (attempt == null) {
            return;
        }
        PaymentLookup result = Objects.requireNonNull(processor.lookup(attempt.method(), attempt.attemptId()),
                "Payment provider returned no reconciliation result");
        transactions.reconcile(attempt, result);
    }
}
