package com.bookstore.service.payment;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.common.exception.PaymentFailedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentProcessor {

    private final PaymentGatewayFactory paymentGatewayFactory;

    public String process(PaymentMethod paymentMethod, BigDecimal amount, String attemptId) {
        PaymentGateway gateway = paymentGatewayFactory.getGateway(paymentMethod);

        log.info("Processing simulated payment of {} using {}", amount, paymentMethod);
        PaymentResult result = gateway.pay(amount, attemptId);

        if (!result.successful()) {
            throw new PaymentFailedException(result.message());
        }
        if (result.transactionId() == null || result.transactionId().isBlank()) {
            throw new IllegalStateException("Payment gateway did not return a transaction ID");
        }

        log.info("Simulated payment successful. Transaction: {}", result.transactionId());
        return result.transactionId();
    }

    public PaymentLookup lookup(PaymentMethod paymentMethod, String attemptId) {
        return paymentGatewayFactory.getGateway(paymentMethod).lookup(attemptId);
    }

    public void refund(PaymentMethod paymentMethod, String transactionId, BigDecimal amount) {
        paymentGatewayFactory.getGateway(paymentMethod).refund(transactionId, amount);
    }
}
