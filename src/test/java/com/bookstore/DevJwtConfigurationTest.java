package com.bookstore;

import com.bookstore.service.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class DevJwtConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> context.getEnvironment().getPropertySources()
                    .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withPropertyValues("spring.profiles.active=dev");

    @Test
    void generatesAValidKeyWhenNoneIsConfigured() {
        runner.run(context -> {
            String secret = context.getEnvironment().getRequiredProperty("app.security.jwt.secret");
            assertThat(Base64.getDecoder().decode(secret)).hasSizeGreaterThanOrEqualTo(32);
            assertThatCode(() -> new JwtService(secret, 60000)).doesNotThrowAnyException();
        });
    }

    @Test
    void usesAnExplicitKeyWhenProvided() {
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        runner.withPropertyValues("JWT_SECRET_KEY=" + secret).run(context ->
                assertThat(context.getEnvironment().getRequiredProperty("app.security.jwt.secret")).isEqualTo(secret));
    }
}
