package com.bookstore.service.payment;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.common.exception.BadRequestException;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class PaymentGatewayFactory {

    private final Map<PaymentMethod, PaymentGateway> gateways;

    public PaymentGatewayFactory(List<PaymentGateway> paymentGateways) {
        Map<PaymentMethod, PaymentGateway> gatewaysByMethod = new EnumMap<>(PaymentMethod.class);
        for (PaymentGateway gateway : paymentGateways) {
            PaymentMethod method = Objects.requireNonNull(gateway.getPaymentMethod(),
                    "Gateway payment method is required");
            if (gatewaysByMethod.putIfAbsent(method, gateway) != null) {
                throw new IllegalStateException("Multiple payment gateways configured for " + method);
            }
        }
        this.gateways = Map.copyOf(gatewaysByMethod);
    }

    public PaymentGateway getGateway(PaymentMethod paymentMethod) {
        PaymentGateway gateway = gateways.get(paymentMethod);
        if (gateway == null) {
            throw new BadRequestException("Unsupported payment method: " + paymentMethod);
        }
        return gateway;
    }
}
