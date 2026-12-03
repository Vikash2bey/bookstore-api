package com.bookstore.service;

import com.bookstore.dto.AddCartItemRequest;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.UpdateCartItemRequest;

public interface CartService {
    CartDto getCart(Long userId);
    CartDto addItem(Long userId, AddCartItemRequest request);
    CartDto updateItem(Long userId, Long bookId, UpdateCartItemRequest request);
    CartDto removeItem(Long userId, Long bookId);
}

