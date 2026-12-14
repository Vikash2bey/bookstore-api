package com.bookstore.service;

import com.bookstore.service.payment.adapter.CardPaymentAdapter;
import com.bookstore.service.payment.provider.CardPaymentGateway;
import com.bookstore.service.payment.provider.SimulatedCardPaymentGateway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentGatewayConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CardPaymentAdapter.class, SimulatedCardPaymentGateway.class);

    @Test
    void defaultProfileRequiresAnExplicitGateway() {
        runner.run(context -> assertThat(context).hasFailed()
                .getFailure().hasRootCauseInstanceOf(org.springframework.beans.factory.NoSuchBeanDefinitionException.class));
    }

    @Test
    void devProfileProvidesTheSimulatedGateway() {
        runner.withPropertyValues("spring.profiles.active=dev").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(CardPaymentGateway.class);
            assertThat(context.getBean(CardPaymentGateway.class)).isInstanceOf(SimulatedCardPaymentGateway.class);
        });
    }
}
