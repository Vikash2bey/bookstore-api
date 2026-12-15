package com.bookstore.service;

import com.bookstore.common.exception.BadRequestException;
import com.bookstore.service.payment.PaymentGateway;
import com.bookstore.service.payment.PaymentGatewayFactory;
import com.bookstore.service.payment.PaymentMethodParser;
import com.bookstore.common.constants.PaymentMethod;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentGatewayFactoryTest {

    @Test
    void selectsAdapterByMethod() {
        PaymentGateway adapter = mock(PaymentGateway.class);
        when(adapter.getPaymentMethod()).thenReturn(PaymentMethod.CARD);
        PaymentGatewayFactory factory = new PaymentGatewayFactory(List.of(adapter));

        assertThat(factory.getGateway(PaymentMethod.CARD)).isSameAs(adapter);
    }

    @Test
    void unsupportedMethodIsRejected() {
        PaymentGatewayFactory factory = new PaymentGatewayFactory(List.of());

        assertThatThrownBy(() -> factory.getGateway(PaymentMethod.CARD))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Unsupported");
    }

    @Test
    void rejectsDuplicateAdapters() {
        PaymentGateway first = mock(PaymentGateway.class);
        PaymentGateway second = mock(PaymentGateway.class);
        when(first.getPaymentMethod()).thenReturn(PaymentMethod.CARD);
        when(second.getPaymentMethod()).thenReturn(PaymentMethod.CARD);

        assertThatThrownBy(() -> new PaymentGatewayFactory(List.of(first, second)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("CARD");
    }

    @Test
    void parsesMethodIgnoringCaseAndWhitespace() {
        assertThat(PaymentMethodParser.parse(" card ")).isEqualTo(PaymentMethod.CARD);
    }

    @Test
    void rejectsUnsupportedAndMissingMethods() {
        assertThatThrownBy(() -> PaymentMethodParser.parse("WIRE"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Unsupported");
        assertThatThrownBy(() -> PaymentMethodParser.parse("  "))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("required");
        assertThatThrownBy(() -> PaymentMethodParser.parse(null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("required");
    }
}
