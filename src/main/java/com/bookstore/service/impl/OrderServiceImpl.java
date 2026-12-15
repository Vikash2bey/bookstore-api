package com.bookstore.service.impl;

import com.bookstore.dto.OrderDto;
import com.bookstore.entity.Order;
import com.bookstore.common.exception.ResourceNotFoundException;
import com.bookstore.mapper.OrderMapper;
import com.bookstore.repository.OrderRepository;
import com.bookstore.service.OrderService;
import com.bookstore.service.order.CheckoutService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderServiceImpl implements OrderService {

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final CheckoutService checkoutService;

    @Override
    public OrderDto createOrder(Long userId, String idempotencyKey) {
        return checkoutService.checkout(userId, idempotencyKey);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderDto> getOrdersForUser(Long userId) {
        List<OrderDto> orders = orderRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(orderMapper::toDto)
                .toList();
        log.debug("Retrieved {} orders for user {}", orders.size(), userId);
        return orders;
    }

    @Override
    @Transactional(readOnly = true)
    public OrderDto getOrder(Long userId, Long orderId) {
        Order order = orderRepository.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        log.debug("Retrieved order {} for user {}", orderId, userId);
        return orderMapper.toDto(order);
    }
}
