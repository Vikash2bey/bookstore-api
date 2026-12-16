package com.bookstore.service;

import com.bookstore.service.payment.PaymentLookup;
import com.bookstore.common.constants.PaymentMethod;
import com.bookstore.service.payment.provider.SimulatedCardPaymentGateway;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulatedCardPaymentGatewayTest {

    @Test
    void repeatedAttemptReturnsOriginalChargeAndCanBeLookedUp() {
        var gateway = new SimulatedCardPaymentGateway();
        var first = gateway.charge(BigDecimal.TEN, "attempt", PaymentMethod.VISA);

        assertThat(gateway.charge(BigDecimal.TEN, "attempt", PaymentMethod.VISA)).isEqualTo(first);
        assertThat(gateway.lookup("attempt"))
                .isEqualTo(new PaymentLookup(PaymentLookup.Outcome.SUCCEEDED, first.transactionId()));
    }

    @Test
    void missingOrLostSimulationStateIsUnknownRatherThanProofOfFailure() {
        var original = new SimulatedCardPaymentGateway();
        original.charge(BigDecimal.TEN, "attempt", PaymentMethod.VISA);

        assertThat(new SimulatedCardPaymentGateway().lookup("attempt").outcome())
                .isEqualTo(PaymentLookup.Outcome.UNKNOWN);
    }

    @Test
    void successfulLookupRequiresTransactionId() {
        assertThatThrownBy(() -> new PaymentLookup(PaymentLookup.Outcome.SUCCEEDED, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PaymentLookup(PaymentLookup.Outcome.SUCCEEDED, " "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
