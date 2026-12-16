package com.bookstore.controller;

import com.bookstore.common.constants.ApiConstant;
import com.bookstore.dto.OrderDto;
import com.bookstore.common.response.ApiResponse;
import com.bookstore.service.OrderService;
import com.bookstore.security.CurrentUser;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;

@RestController
@RequestMapping(ApiConstant.ORDERS)
@SecurityRequirement(name = "bearerAuth")
@RequiredArgsConstructor
public class OrderController {

    private final CurrentUser currentUser;
    private final OrderService orderService;

    @PostMapping
    public ResponseEntity<ApiResponse<OrderDto>> createOrder(
            @RequestHeader(value = ApiConstant.IDEMPOTENCY_KEY_HEADER, required = false) @Size(max = 255) String idempotencyKey,
            Authentication authentication) {

        Long userId = currentUser.id(authentication);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Order created successfully",
                        orderService.createOrder(userId, idempotencyKey)));
    }

    @GetMapping
    public ApiResponse<PagedModel<OrderDto>> getOrders(Authentication authentication,
            @ParameterObject @PageableDefault(size = 20, sort = {"createdAt", "id"},
                    direction = Sort.Direction.DESC) Pageable pageable) {
        return ApiResponse.success("Orders retrieved successfully",
                new PagedModel<>(orderService.getOrdersForUser(currentUser.id(authentication), pageable)));
    }

    @GetMapping("/{orderId}")
    public ApiResponse<OrderDto> getOrder(@PathVariable @Positive Long orderId, Authentication authentication) {
        return ApiResponse.success("Order retrieved successfully",
                orderService.getOrder(currentUser.id(authentication), orderId));
    }
}
