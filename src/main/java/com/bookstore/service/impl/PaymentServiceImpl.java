package com.bookstore.service.impl;

import com.bookstore.dto.OrderDto;
import com.bookstore.exception.BadRequestException;
import com.bookstore.service.PaymentService;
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

    @Override
    // Reject an outer transaction so the gateway call cannot hold database locks.
    @Transactional(propagation = Propagation.NEVER)
    public OrderDto payForOrder(Long userId, Long orderId, String paymentMethod) {
        PaymentStart start = paymentTransactions.start(userId, orderId, paymentMethod);
        if (start.alreadyPaid()) {
            return start.paidOrder();
        }

        boolean paid;
        try {
            paid = start.adapter().pay(start.request());
        } catch (RuntimeException ex) {
            log.error("Payment outcome for order {} is unknown; reconciliation is required", orderId, ex);
            throw ex;
        }

        try {
            if (!paid) {
                paymentTransactions.fail(userId, orderId, "Payment failed or was rejected");
            } else {
                return paymentTransactions.complete(userId, orderId);
            }
        } catch (RuntimeException ex) {
            log.error("Failed to record payment outcome for order {}; reconciliation is required", orderId, ex);
            throw ex;
        }
        throw new BadRequestException("Payment failed or was rejected");
    }
}
