package com.bookstore.service.impl;

import com.bookstore.dto.OrderDto;
import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.service.PaymentService;
import com.bookstore.service.payment.PaymentProcessor;
import com.bookstore.service.payment.PaymentMethodParser;
import com.bookstore.service.payment.PaymentTransactionService;
import com.bookstore.service.payment.PaymentTransactionService.PaymentStart;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentServiceImpl implements PaymentService {

    private final PaymentTransactionService paymentTransactions;
    private final PaymentProcessor paymentProcessor;

    @Override
    // Reject an outer transaction so the gateway call cannot hold database locks.
    @Transactional(propagation = Propagation.NEVER)
    public OrderDto payForOrder(Long userId, Long orderId, String paymentMethod) {
        PaymentStart start = paymentTransactions.start(userId, orderId);
        if (start.alreadyPaid()) {
            return start.paidOrder();
        }

        PaymentMethod method;
        String transactionId;
        try {
            method = PaymentMethodParser.parse(paymentMethod);
            transactionId = paymentProcessor.process(method, start.amount());
        } catch (RuntimeException ex) {
            releaseQuietly(userId, orderId, PaymentStatus.FAILED, ex.getMessage(), ex);
            throw ex;
        }

        try {
            OrderDto result = paymentTransactions.complete(userId, orderId, transactionId);
            log.info("Order created successfully with id: {}", orderId);
            return result;
        } catch (RuntimeException ex) {
            RuntimeException refundFailure = refundQuietly(method, transactionId, start.amount(), ex);
            PaymentStatus status = refundFailure == null
                    ? PaymentStatus.REFUNDED
                    : PaymentStatus.REFUND_FAILED;
            String reason = refundFailure == null ? null : refundFailure.getMessage();
            releaseQuietly(userId, orderId, status, reason, ex);
            throw ex;
        }
    }

    private RuntimeException refundQuietly(PaymentMethod method, String transactionId,
                                           BigDecimal amount, RuntimeException cause) {
        try {
            paymentProcessor.refund(method, transactionId, amount);
            return null;
        } catch (RuntimeException refundFailure) {
            log.error("Refund failed for transaction {} after order confirmation failed",
                    transactionId, refundFailure);
            cause.addSuppressed(refundFailure);
            return refundFailure;
        }
    }

    private void releaseQuietly(Long userId, Long orderId, PaymentStatus status,
                                String reason, RuntimeException cause) {
        try {
            paymentTransactions.release(userId, orderId, status, reason);
        } catch (RuntimeException releaseFailure) {
            log.error("Could not release order {} with payment status {}", orderId, status, releaseFailure);
            cause.addSuppressed(releaseFailure);
        }
    }
}
