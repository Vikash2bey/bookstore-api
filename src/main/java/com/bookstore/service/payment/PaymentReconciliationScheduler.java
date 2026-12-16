package com.bookstore.service.payment;

import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.repository.OrderRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

@Component
@Slf4j
public class PaymentReconciliationScheduler {

    private final OrderRepository orders;
    private final PaymentReconciliationService reconciliation;
    private final Duration attemptTimeout;

    public PaymentReconciliationScheduler(OrderRepository orders, PaymentReconciliationService reconciliation,
            @Value("${app.payments.attempt-timeout:PT5M}") String attemptTimeout) {
        this.orders = orders;
        this.reconciliation = reconciliation;
        this.attemptTimeout = Duration.parse(attemptTimeout);
        if (this.attemptTimeout.isZero() || this.attemptTimeout.isNegative()) {
            throw new IllegalArgumentException("Payment attempt timeout must be positive");
        }
    }

    @Scheduled(fixedDelayString = "${app.payments.reconciliation-check-interval:PT1M}")
    public void reconcilePayments() {
        LocalDateTime cutoff = LocalDateTime.now().minus(attemptTimeout);
        long afterId = 0;
        List<Long> ids;
        do {
            ids = orders.findPaymentReconciliationIds(PaymentStatus.IN_PROGRESS,
                    PaymentStatus.RECONCILIATION_REQUIRED, cutoff, afterId, PageRequest.of(0, 100));
            for (Long id : ids) {
                try {
                    reconciliation.reconcile(id, cutoff);
                } catch (RuntimeException ex) {
                    log.error("Failed to reconcile payment for order {}; will retry on the next check", id, ex);
                }
                afterId = id;
            }
        } while (ids.size() == 100);
    }
}
