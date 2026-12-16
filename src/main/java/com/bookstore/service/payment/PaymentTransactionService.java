package com.bookstore.service.payment;

import com.bookstore.dto.OrderDto;
import com.bookstore.entity.Order;
import com.bookstore.common.constants.PaymentStatus;
import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.common.exception.BadRequestException;
import com.bookstore.common.exception.ConflictException;
import com.bookstore.common.exception.ResourceNotFoundException;
import com.bookstore.mapper.OrderMapper;
import com.bookstore.repository.OrderRepository;
import com.bookstore.service.order.OrderReservation;
import com.bookstore.service.order.OrderStockRestorationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentTransactionService {

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final OrderStockRestorationService stockRestorer;
    private final OrderReservation orderReservation;

    @Transactional(noRollbackFor = BadRequestException.class)
    public PaymentStart start(Long userId, Long orderId, String paymentMethod) {
        Order order = findForUpdate(userId, orderId);
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            return new PaymentStart(true, orderMapper.toDto(order), null, null, null);
        }
        if (isUnresolved(order)) {
            throw new ConflictException("Payment is in progress or awaiting reconciliation");
        }
        if (order.getPaymentStatus() == PaymentStatus.FAILED) {
            throw new BadRequestException("This order has already failed and cannot be paid");
        }
        if (order.getPaymentStatus() == PaymentStatus.EXPIRED || orderReservation.expireIfDue(order)) {
            throw new BadRequestException("This order has expired and cannot be paid");
        }
        if (order.getPaymentStatus() != PaymentStatus.PENDING) {
            throw new ConflictException("This order is not awaiting payment");
        }
        PaymentMethod method = PaymentMethodParser.parse(paymentMethod);
        order.startPayment(method, UUID.randomUUID().toString(), LocalDateTime.now());
        orderRepository.save(order);
        return new PaymentStart(false, null, order.getTotalAmount(), order.getPaymentAttemptId(), method);
    }

    @Transactional
    public OrderDto complete(Long userId, Long orderId, String transactionId) {
        Order order = findForUpdate(userId, orderId);
        order.confirmPayment(transactionId);
        log.info("Payment completed for order {} with transaction {}", orderId, transactionId);
        return orderMapper.toDto(orderRepository.save(order));
    }

    @Transactional
    public void requireReconciliation(Long userId, Long orderId) {
        Order order = findForUpdate(userId, orderId);
        if (isUnresolved(order)) {
            order.requirePaymentReconciliation();
            log.warn("Payment for order {} requires reconciliation; stock remains reserved", orderId);
        }
    }

    @Transactional
    public PaymentAttempt prepareReconciliation(Long orderId, LocalDateTime cutoff) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        if (!isUnresolved(order)) {
            return null;
        }
        LocalDateTime started = order.getPaymentStartedAt() != null
                ? order.getPaymentStartedAt() : order.getCreatedAt();
        if (order.getPaymentStatus() == PaymentStatus.IN_PROGRESS && started.isAfter(cutoff)) {
            return null;
        }
        order.requirePaymentReconciliation();
        if (order.getPaymentAttemptId() == null || order.getPaymentMethod() == null) {
            log.error("Order {} has no payment attempt reference or method; provider investigation is required",
                    orderId);
            return null;
        }
        return new PaymentAttempt(orderId, order.getPaymentAttemptId(), order.getPaymentMethod());
    }

    @Transactional
    public void reconcile(PaymentAttempt attempt, PaymentLookup result) {
        Order order = orderRepository.findByIdForUpdate(attempt.orderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        if (!isUnresolved(order) || !attempt.attemptId().equals(order.getPaymentAttemptId())) {
            return;
        }
        switch (result.outcome()) {
            case SUCCEEDED -> {
                order.confirmPayment(result.transactionId());
                log.info("Reconciled successful payment for order {}", order.getId());
            }
            case FAILED -> markReleased(order, PaymentStatus.FAILED, "Provider confirmed payment failure");
            case UNKNOWN -> log.warn("Payment outcome for order {} is unknown; retaining stock and retrying reconciliation",
                    order.getId());
        }
    }

    @Transactional
    public void release(Long userId, Long orderId, PaymentStatus paymentStatus, String reason) {
        if (paymentStatus != PaymentStatus.FAILED
                && paymentStatus != PaymentStatus.REFUNDED
                && paymentStatus != PaymentStatus.REFUND_FAILED) {
            throw new IllegalArgumentException("Invalid payment release status: " + paymentStatus);
        }
        markReleased(findInProgress(userId, orderId), paymentStatus, reason);
    }

    private Order findInProgress(Long userId, Long orderId) {
        Order order = findForUpdate(userId, orderId);
        requireUnresolved(order);
        return order;
    }

    private void requireUnresolved(Order order) {
        if (!isUnresolved(order)) {
            throw new ConflictException("Payment is no longer in progress");
        }
    }

    private boolean isUnresolved(Order order) {
        return order.hasUnresolvedPayment();
    }

    private Order findForUpdate(Long userId, Long orderId) {
        return orderRepository.findByIdAndUserIdForUpdate(orderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
    }

    private void markReleased(Order order, PaymentStatus paymentStatus, String reason) {
        order.releasePayment(paymentStatus);
        stockRestorer.restore(order);
        orderRepository.save(order);
        log.warn("Order {} released with payment status {}: {}", order.getId(), paymentStatus, reason);
    }

    public record PaymentStart(boolean alreadyPaid, OrderDto paidOrder, BigDecimal amount,
                               String attemptId, PaymentMethod method) {}

    public record PaymentAttempt(Long orderId, String attemptId, PaymentMethod method) {}
}
