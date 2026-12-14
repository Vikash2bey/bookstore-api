package com.bookstore.service.impl;

import com.bookstore.dto.AddCartItemRequest;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.UpdateCartItemRequest;
import com.bookstore.entity.Book;
import com.bookstore.entity.Cart;
import com.bookstore.entity.CartItem;
import com.bookstore.entity.User;
import com.bookstore.common.exception.BadRequestException;
import com.bookstore.common.exception.ResourceNotFoundException;
import com.bookstore.mapper.CartMapper;
import com.bookstore.repository.BookRepository;
import com.bookstore.repository.CartRepository;
import com.bookstore.repository.UserRepository;
import com.bookstore.service.CartService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class CartServiceImpl implements CartService {

    private final CartRepository cartRepository;
    private final UserRepository userRepository;
    private final BookRepository bookRepository;
    private final CartMapper cartMapper;

    @Override
    @Transactional
    public CartDto getCart(Long userId) {
        User user = getUserForUpdate(userId);
        Cart cart = getOrCreateCart(user);
        log.debug("Retrieved cart for user {} with {} items", userId, cart.getItems().size());
        return cartMapper.toDto(cart);
    }

    @Override
    @Transactional
    public CartDto addItem(Long userId, AddCartItemRequest request) {
        User user = getUserForUpdate(userId);

        Book book = bookRepository.findById(request.bookId())
                .orElseThrow(() -> new ResourceNotFoundException("Book not found"));

        if (!Boolean.TRUE.equals(book.getActive())) {
            throw new BadRequestException("Book is unavailable");
        }

        Cart cart = getOrCreateCart(user);

        CartItem existingItem = cart.getItems().stream()
                .filter(item -> item.getBook().getId().equals(book.getId()))
                .findFirst()
                .orElse(null);

        if (existingItem == null) {
            CartItem newItem = CartItem.builder()
                    .cart(cart)
                    .book(book)
                    .quantity(request.quantity())
                    .build();
            cart.getItems().add(newItem);
        } else {
            log.debug("Increasing quantity of book {} in cart for user {}", book.getId(), userId);
            try {
                existingItem.setQuantity(Math.addExact(existingItem.getQuantity(), request.quantity()));
            } catch (ArithmeticException ex) {
                throw new BadRequestException("Cart item quantity is too large");
            }
        }

        cartRepository.save(cart);
        log.info("Added book {} to cart for user {}", book.getId(), userId);
        return cartMapper.toDto(cart);
    }

    @Override
    @Transactional
    public CartDto updateItem(Long userId, Long bookId, UpdateCartItemRequest request) {
        User user = getUserForUpdate(userId);
        Cart cart = getOrCreateCart(user);
        CartItem item = cart.getItems().stream()
                .filter(cartItem -> cartItem.getBook().getId().equals(bookId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Item not found in cart"));

        item.setQuantity(request.quantity());
        Cart savedCart = cartRepository.save(cart);
        log.info("Updated book {} quantity in cart for user {}", bookId, userId);
        return cartMapper.toDto(savedCart);
    }

    @Override
    @Transactional
    public CartDto removeItem(Long userId, Long bookId) {
        User user = getUserForUpdate(userId);
        Cart cart = getOrCreateCart(user);
        boolean removed = cart.getItems().removeIf(item -> item.getBook().getId().equals(bookId));

        if (!removed) {
            throw new ResourceNotFoundException("Item not found in cart");
        }

        Cart savedCart = cartRepository.save(cart);
        log.info("Removed book {} from cart for user {}", bookId, userId);
        return cartMapper.toDto(savedCart);
    }

    private User getUserForUpdate(Long userId) {
        return userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private Cart getOrCreateCart(User user) {
        return cartRepository.findByUserIdForUpdate(user.getId())
                .orElseGet(() -> cartRepository.save(Cart.builder().user(user).build()));
    }
}
