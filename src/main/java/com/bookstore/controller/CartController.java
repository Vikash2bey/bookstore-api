package com.bookstore.controller;

import com.bookstore.common.constants.ApiConstant;
import com.bookstore.dto.AddCartItemRequest;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.UpdateCartItemRequest;
import com.bookstore.common.response.ApiResponse;
import com.bookstore.service.CartService;
import com.bookstore.security.CurrentUser;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiConstant.CART)
@SecurityRequirement(name = "bearerAuth")
@RequiredArgsConstructor
public class CartController {

    private final CartService cartService;
    private final CurrentUser currentUser;

    @GetMapping
    public ApiResponse<CartDto> getCart(Authentication authentication) {
        return ApiResponse.success("Cart retrieved successfully",
                cartService.getCart(currentUser.id(authentication)));
    }

    @PostMapping(ApiConstant.CART_ITEMS)
    public ResponseEntity<ApiResponse<CartDto>> addItem(@Valid @RequestBody AddCartItemRequest request,
                                                        Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Cart item added successfully",
                        cartService.addItem(currentUser.id(authentication), request)));
    }

    @PutMapping(ApiConstant.CART_ITEMS + "/{bookId}")
    public ApiResponse<CartDto> updateItem(@PathVariable @Positive Long bookId,
                                           @Valid @RequestBody UpdateCartItemRequest request,
                                           Authentication authentication) {
        return ApiResponse.success("Cart item updated successfully",
                cartService.updateItem(currentUser.id(authentication), bookId, request));
    }

    @DeleteMapping(ApiConstant.CART_ITEMS + "/{bookId}")
    public ApiResponse<CartDto> removeItem(@PathVariable @Positive Long bookId,
                                           Authentication authentication) {
        return ApiResponse.success("Cart item removed successfully",
                cartService.removeItem(currentUser.id(authentication), bookId));
    }
}
