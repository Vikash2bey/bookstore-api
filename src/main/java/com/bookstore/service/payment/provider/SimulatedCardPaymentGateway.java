package com.bookstore.service.payment.provider;

import com.bookstore.service.payment.PaymentResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

@Component
@Profile("dev")
@Slf4j
public class SimulatedCardPaymentGateway implements CardPaymentGateway {

    @Override
    public PaymentResult charge(BigDecimal amount) {
        String transactionId = UUID.randomUUID().toString();
        log.info("Processing simulated card payment of {}; transaction {}", amount, transactionId);
        return new PaymentResult(true, "Payment successful", transactionId);
    }

    @Override
    public void refund(String transactionId, BigDecimal amount) {
        log.info("Processing simulated refund of {} for transaction {}", amount, transactionId);
    }
}
