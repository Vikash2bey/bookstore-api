package com.bookstore.service;

import com.bookstore.dto.OrderDto;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface OrderService {
    OrderDto createOrder(Long userId, String idempotencyKey);
    Page<OrderDto> getOrdersForUser(Long userId, Pageable pageable);
    OrderDto getOrder(Long userId, Long orderId);
}
