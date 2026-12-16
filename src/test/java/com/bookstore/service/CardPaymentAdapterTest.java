package com.bookstore.service;

import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.service.payment.PaymentGatewayFactory;
import com.bookstore.service.payment.PaymentLookup;
import com.bookstore.service.payment.PaymentResult;
import com.bookstore.service.payment.adapter.MasterPaymentAdapter;
import com.bookstore.service.payment.adapter.VisaPaymentAdapter;
import com.bookstore.service.payment.provider.CardPaymentGateway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CardPaymentAdapterTest {

    @ParameterizedTest
    @EnumSource(PaymentMethod.class)
    void selectsBrandAndDelegatesChargeLookupAndRefund(PaymentMethod method) {
        CardPaymentGateway provider = mock(CardPaymentGateway.class);
        var factory = new PaymentGatewayFactory(List.of(
                new MasterPaymentAdapter(provider), new VisaPaymentAdapter(provider)));
        var result = new PaymentResult(true, "Charged", "transaction");
        var lookup = new PaymentLookup(PaymentLookup.Outcome.SUCCEEDED, "transaction");
        when(provider.charge(BigDecimal.TEN, "attempt", method)).thenReturn(result);
        when(provider.lookup("attempt")).thenReturn(lookup);

        var adapter = factory.getGateway(method);
        assertThat(adapter.getPaymentMethod()).isEqualTo(method);
        assertThat(adapter.pay(BigDecimal.TEN, "attempt")).isSameAs(result);
        assertThat(adapter.lookup("attempt")).isSameAs(lookup);
        adapter.refund("transaction", BigDecimal.TEN);

        verify(provider).charge(BigDecimal.TEN, "attempt", method);
        verify(provider).refund("transaction", BigDecimal.TEN);
    }
}
