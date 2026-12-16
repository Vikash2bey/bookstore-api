package com.bookstore.controller;

import com.bookstore.common.constants.ApiConstant;
import com.bookstore.dto.OrderDto;
import com.bookstore.common.response.ApiResponse;
import com.bookstore.service.PaymentService;
import com.bookstore.security.CurrentUser;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiConstant.ORDERS)
@SecurityRequirement(name = "bearerAuth")
@RequiredArgsConstructor
public class PaymentController {

    private final CurrentUser currentUser;
    private final PaymentService paymentService;

    @PostMapping("/{orderId}/pay")
    public ApiResponse<OrderDto> payOrder(
            @PathVariable @Positive Long orderId,
            @Parameter(schema = @Schema(allowableValues = {"MASTER", "VISA"}))
            @RequestParam @Size(max = 255) String paymentMethod,
            Authentication authentication) {
        return ApiResponse.success("Payment completed successfully",
                paymentService.payForOrder(currentUser.id(authentication), orderId, paymentMethod));
    }
}
