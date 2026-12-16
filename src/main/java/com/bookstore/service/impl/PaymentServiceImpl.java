package com.bookstore.service.impl;

import com.bookstore.dto.OrderDto;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.common.exception.PaymentFailedException;
import com.bookstore.service.PaymentService;
import com.bookstore.service.payment.PaymentProcessor;
import com.bookstore.service.payment.PaymentTransactionService;
import com.bookstore.service.payment.PaymentTransactionService.PaymentStart;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
        PaymentStart start = paymentTransactions.start(userId, orderId, paymentMethod);
        if (start.alreadyPaid()) {
            return start.paidOrder();
        }

        String transactionId;
        try {
            transactionId = paymentProcessor.process(start.method(), start.amount(), start.attemptId());
        } catch (PaymentFailedException ex) {
            releaseQuietly(userId, orderId, PaymentStatus.FAILED, ex.getMessage(), ex);
            throw ex;
        } catch (RuntimeException ex) {
            reconcileAfterFailure(userId, orderId, ex);
            throw ex;
        }

        try {
            OrderDto result = paymentTransactions.complete(userId, orderId, transactionId);
            log.info("Payment completed successfully for order {}", orderId);
            return result;
        } catch (RuntimeException ex) {
            reconcileAfterFailure(userId, orderId, ex);
            throw ex;
        }
    }

    private void reconcileAfterFailure(Long userId, Long orderId, RuntimeException cause) {
        log.error("Payment outcome for order {} requires reconciliation", orderId, cause);
        try {
            paymentTransactions.requireReconciliation(userId, orderId);
        } catch (RuntimeException reconciliationFailure) {
            log.error("Could not mark order {} for reconciliation; timeout recovery will retry", orderId,
                    reconciliationFailure);
            cause.addSuppressed(reconciliationFailure);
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
