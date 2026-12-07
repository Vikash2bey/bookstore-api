package com.bookstore.service;

import com.bookstore.exception.BadRequestException;
import com.bookstore.service.payment.PaymentAdapter;
import com.bookstore.service.payment.PaymentAdapterFactory;
import com.bookstore.service.payment.PaymentMethod;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentAdapterFactoryTest {

    @Test
    void selectsAdapterByMethod() {
        PaymentAdapter adapter = mock(PaymentAdapter.class);
        when(adapter.getPaymentMethod()).thenReturn(PaymentMethod.CARD);
        PaymentAdapterFactory factory = new PaymentAdapterFactory(List.of(adapter));

        assertThat(factory.getAdapter(PaymentMethod.CARD)).isSameAs(adapter);
    }

    @Test
    void unsupportedMethodIsRejected() {
        PaymentAdapterFactory factory = new PaymentAdapterFactory(List.of());

        assertThatThrownBy(() -> factory.getAdapter(PaymentMethod.CARD))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Unsupported");
    }

    @Test
    void rejectsDuplicateAdapters() {
        PaymentAdapter first = mock(PaymentAdapter.class);
        PaymentAdapter second = mock(PaymentAdapter.class);
        when(first.getPaymentMethod()).thenReturn(PaymentMethod.CARD);
        when(second.getPaymentMethod()).thenReturn(PaymentMethod.CARD);

        assertThatThrownBy(() -> new PaymentAdapterFactory(List.of(first, second)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("CARD");
    }

    @Test
    void parsesMethodIgnoringCaseAndWhitespace() {
        assertThat(PaymentMethod.parse(" card ")).isEqualTo(PaymentMethod.CARD);
    }

    @Test
    void rejectsUnsupportedAndMissingMethods() {
        assertThatThrownBy(() -> PaymentMethod.parse("WIRE"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Unsupported");
        assertThatThrownBy(() -> PaymentMethod.parse("  "))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("required");
        assertThatThrownBy(() -> PaymentMethod.parse(null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("required");
    }
}
