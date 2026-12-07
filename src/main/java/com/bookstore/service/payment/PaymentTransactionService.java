package com.bookstore.service.payment;

import com.bookstore.dto.OrderDto;
import com.bookstore.dto.payment.PaymentRequest;
import com.bookstore.entity.Order;
import com.bookstore.entity.OrderStatus;
import com.bookstore.exception.BadRequestException;
import com.bookstore.exception.ConflictException;
import com.bookstore.exception.ResourceNotFoundException;
import com.bookstore.mapper.OrderMapper;
import com.bookstore.repository.OrderRepository;
import com.bookstore.service.order.OrderReservation;
import com.bookstore.service.order.OrderStockRestorationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentTransactionService {

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final PaymentAdapterFactory paymentAdapterFactory;
    private final OrderStockRestorationService stockRestorer;
    private final OrderReservation orderReservation;

    @Transactional(noRollbackFor = BadRequestException.class)
    public PaymentStart start(Long userId, Long orderId, String paymentMethod) {
        Order order = findForUpdate(userId, orderId);
        if (order.getStatus() == OrderStatus.PAID) {
            return new PaymentStart(true, orderMapper.toDto(order), null, null);
        }
        if (order.getStatus() == OrderStatus.PAYMENT_IN_PROGRESS) {
            throw new ConflictException("Payment is in progress or awaiting reconciliation");
        }
        if (order.getStatus() == OrderStatus.FAILED) {
            throw new BadRequestException("This order has already failed and cannot be paid");
        }
        if (order.getStatus() == OrderStatus.EXPIRED || orderReservation.expireIfDue(order)) {
            throw new BadRequestException("This order has expired and cannot be paid");
        }
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new ConflictException("This order is not awaiting payment");
        }
        try {
            PaymentAdapter adapter = paymentAdapterFactory.getAdapter(PaymentMethod.parse(paymentMethod));
            order.setStatus(OrderStatus.PAYMENT_IN_PROGRESS);
            order.setPaymentStartedAt(LocalDateTime.now());
            orderRepository.save(order);
            return new PaymentStart(false, null, new PaymentRequest(order.getId(), order.getTotalAmount()), adapter);
        } catch (BadRequestException ex) {
            markFailed(order, ex.getMessage());
            throw ex;
        }
    }

    @Transactional
    public OrderDto complete(Long userId, Long orderId) {
        Order order = findInProgress(userId, orderId);
        order.setStatus(OrderStatus.PAID);
        log.info("Payment completed for order {}", orderId);
        return orderMapper.toDto(orderRepository.save(order));
    }

    @Transactional
    public void fail(Long userId, Long orderId, String reason) {
        markFailed(findInProgress(userId, orderId), reason);
    }

    private Order findInProgress(Long userId, Long orderId) {
        Order order = findForUpdate(userId, orderId);
        if (order.getStatus() != OrderStatus.PAYMENT_IN_PROGRESS) {
            throw new ConflictException("Payment is no longer in progress");
        }
        return order;
    }

    private Order findForUpdate(Long userId, Long orderId) {
        return orderRepository.findByIdAndUserIdForUpdate(orderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
    }

    private void markFailed(Order order, String reason) {
        stockRestorer.restore(order);
        order.setStatus(OrderStatus.FAILED);
        orderRepository.save(order);
        log.warn("Order {} marked as FAILED: {}", order.getId(), reason);
    }

    public record PaymentStart(boolean alreadyPaid, OrderDto paidOrder, PaymentRequest request,
                               PaymentAdapter adapter) {}
}
