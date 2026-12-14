package com.bookstore.service.payment;

import com.bookstore.dto.OrderDto;
import com.bookstore.entity.Order;
import com.bookstore.common.constants.OrderStatus;
import com.bookstore.common.constants.PaymentStatus;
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

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentTransactionService {

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final OrderStockRestorationService stockRestorer;
    private final OrderReservation orderReservation;

    @Transactional(noRollbackFor = BadRequestException.class)
    public PaymentStart start(Long userId, Long orderId) {
        Order order = findForUpdate(userId, orderId);
        if (order.getPaymentStatus() == PaymentStatus.PAID) {
            return new PaymentStart(true, orderMapper.toDto(order), null);
        }
        if (order.getPaymentStatus() == PaymentStatus.IN_PROGRESS) {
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
        order.setPaymentStatus(PaymentStatus.IN_PROGRESS);
        order.setPaymentStartedAt(LocalDateTime.now());
        orderRepository.save(order);
        return new PaymentStart(false, null, order.getTotalAmount());
    }

    @Transactional
    public OrderDto complete(Long userId, Long orderId, String transactionId) {
        Order order = findInProgress(userId, orderId);
        order.setPaymentStatus(PaymentStatus.PAID);
        order.setStatus(OrderStatus.CONFIRMED);
        log.info("Payment completed for order {} with transaction {}", orderId, transactionId);
        return orderMapper.toDto(orderRepository.save(order));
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
        if (order.getPaymentStatus() != PaymentStatus.IN_PROGRESS) {
            throw new ConflictException("Payment is no longer in progress");
        }
        return order;
    }

    private Order findForUpdate(Long userId, Long orderId) {
        return orderRepository.findByIdAndUserIdForUpdate(orderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
    }

    private void markReleased(Order order, PaymentStatus paymentStatus, String reason) {
        stockRestorer.restore(order);
        order.setPaymentStatus(paymentStatus);
        order.setStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);
        log.warn("Order {} released with payment status {}: {}", order.getId(), paymentStatus, reason);
    }

    public record PaymentStart(boolean alreadyPaid, OrderDto paidOrder, BigDecimal amount) {}
}
