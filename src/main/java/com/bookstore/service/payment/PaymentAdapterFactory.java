package com.bookstore.service.payment;

import com.bookstore.exception.BadRequestException;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class PaymentAdapterFactory {

    private final Map<PaymentMethod, PaymentAdapter> adapters;

    public PaymentAdapterFactory(List<PaymentAdapter> paymentAdapters) {
        Map<PaymentMethod, PaymentAdapter> adaptersByMethod = new EnumMap<>(PaymentMethod.class);
        for (PaymentAdapter adapter : paymentAdapters) {
            PaymentMethod method = Objects.requireNonNull(adapter.getPaymentMethod(), "Adapter payment method is required");
            if (adaptersByMethod.putIfAbsent(method, adapter) != null) {
                throw new IllegalStateException("Multiple payment adapters configured for " + method);
            }
        }
        this.adapters = Map.copyOf(adaptersByMethod);
    }

    public PaymentAdapter getAdapter(PaymentMethod paymentMethod) {
        PaymentAdapter adapter = adapters.get(paymentMethod);
        if (adapter == null) {
            throw new BadRequestException("Unsupported payment method: " + paymentMethod);
        }
        return adapter;
    }
}
