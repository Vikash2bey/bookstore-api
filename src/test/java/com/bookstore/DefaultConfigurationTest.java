package com.bookstore;

import com.bookstore.config.DataInitializer;
import com.bookstore.service.order.OrderExpirationScheduler;
import com.bookstore.service.payment.PaymentReconciliationScheduler;
import com.bookstore.service.payment.provider.CardPaymentGateway;
import com.bookstore.service.payment.provider.SimulatedCardPaymentGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:defaultconfig;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "app.security.jwt.secret=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class DefaultConfigurationTest {

    @Autowired
    private Environment environment;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private WebApplicationContext webContext;

    @MockitoBean
    private CardPaymentGateway gateway;

    @MockitoBean
    private OrderExpirationScheduler scheduler;

    @MockitoBean
    private PaymentReconciliationScheduler reconciliationScheduler;

    @Test
    void defaultProfileDoesNotEnableDevelopmentFeatures() throws Exception {
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("none");
        assertThat(environment.getProperty("spring.sql.init.mode")).isEqualTo("never");
        assertThat(environment.getProperty("spring.h2.console.enabled", Boolean.class)).isFalse();
        assertThat(context.getBeansOfType(DataInitializer.class)).isEmpty();
        assertThat(context.getBeansOfType(SimulatedCardPaymentGateway.class)).isEmpty();
        assertThat(context.containsBean("h2ConsoleServletRegistration")).isFalse();

        MockMvc mvc = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity()).build();
        mvc.perform(get("/h2-console/")).andExpect(status().is4xxClientError());
        mvc.perform(options("/api/v1/books")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }
}
