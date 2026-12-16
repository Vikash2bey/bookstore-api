package com.bookstore.service.payment.provider;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.service.payment.PaymentResult;
import com.bookstore.service.payment.PaymentLookup;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Slf4j
public class SimulatedCardPaymentGateway implements CardPaymentGateway {

    private final Map<String, PaymentResult> attempts = new ConcurrentHashMap<>();

    @Override
    public PaymentResult charge(BigDecimal amount, String attemptId, PaymentMethod method) {
        return attempts.computeIfAbsent(attemptId, id -> {
            String transactionId = UUID.randomUUID().toString();
            log.info("Processing simulated {} payment of {}; transaction {}", method, amount, transactionId);
            return new PaymentResult(true, "Payment successful", transactionId);
        });
    }

    @Override
    public PaymentLookup lookup(String attemptId) {
        PaymentResult result = attempts.get(attemptId);
        return result == null
                ? new PaymentLookup(PaymentLookup.Outcome.UNKNOWN, null)
                : new PaymentLookup(PaymentLookup.Outcome.SUCCEEDED, result.transactionId());
    }

    @Override
    public void refund(String transactionId, BigDecimal amount) {
        log.info("Processing simulated refund of {} for transaction {}", amount, transactionId);
    }
}
