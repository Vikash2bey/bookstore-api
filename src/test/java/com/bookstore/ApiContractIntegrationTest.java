package com.bookstore;

import com.bookstore.dto.AddCartItemRequest;
import com.bookstore.dto.auth.AuthResponse;
import com.bookstore.dto.auth.RegisterRequest;
import com.bookstore.entity.Book;
import com.bookstore.entity.User;
import com.bookstore.service.CartService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiContractIntegrationTest extends IntegrationTestSupport {

    @Autowired
    CartService cartService;

    @Test
    void invalidRequestsReturnConsistentValidationErrors() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Valid User", "validation@example.com", "password123"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class).token();

        mockMvc.perform(post("/api/v1/cart/items").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookId\":-1,\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(put("/api/v1/cart/items/{bookId}", 0).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(get("/api/v1/orders/not-a-number").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "x".repeat(256)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void validationResponsesIncludeAllFieldAndParameterErrors() throws Exception {
        String registerResponse = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"A\",\"email\":\"invalid\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        var registerErrors = objectMapper.readTree(registerResponse).path("data");
        assertThat(registerErrors.path("username").asText())
                .isEqualTo("Name must be between 2 and 80 characters");
        assertThat(registerErrors.path("email").asText()).isEqualTo("Email should be valid");
        assertThat(registerErrors.path("password").asText())
                .isEqualTo("Password must have at least 6 characters");

        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Valid User", "errors@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String token = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class).token();

        String methodResponse = mockMvc.perform(put("/api/v1/cart/items/{bookId}", 0)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(methodResponse).path("message").asText())
                .isEqualTo("Request validation failed");

        mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "x".repeat(256)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        String multipleErrors = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        var loginErrors = objectMapper.readTree(multipleErrors).path("data");
        assertThat(loginErrors.path("email").asText()).isEqualTo("Email is required");
        assertThat(loginErrors.path("password").asText()).isEqualTo("Password is required");

        String malformed = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(malformed).path("success").asBoolean()).isFalse();
    }

    @Test
    void frameworkAndSecurityExceptionsKeepTheirHttpStatuses() throws Exception {
        mockMvc.perform(post("/api/v1/books")).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.TEXT_PLAIN).content("invalid"))
                .andExpect(status().isUnsupportedMediaType());

        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Security User", "security-error@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        User user = userRepository.findById(auth.userId()).orElseThrow();
        Long orderId = createOrderForBook(user, createReservationBook());
        when(cardPaymentGateway.charge(any(), any(), any())).thenThrow(new AccessDeniedException("Denied"));

        mockMvc.perform(post("/api/v1/orders/{orderId}/pay", orderId)
                        .param("paymentMethod", "VISA")
                        .header("Authorization", "Bearer " + auth.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void openApiDescribesBookAndPaymentEndpoints() throws Exception {
        String response = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/books']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/register'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cart'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cart/items'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cart/items/{bookId}'].put").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cart/items/{bookId}'].delete").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].post").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{orderId}'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/orders/{orderId}/pay'].post.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andReturn().getResponse().getContentAsString();
        var paths = objectMapper.readTree(response).path("paths");
        assertThat(paths.size()).isEqualTo(9);
        for (String path : List.of("/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/books",
                "/api/v1/cart", "/api/v1/cart/items", "/api/v1/cart/items/{bookId}",
                "/api/v1/orders", "/api/v1/orders/{orderId}", "/api/v1/orders/{orderId}/pay")) {
            assertThat(paths.has(path)).as(path).isTrue();
        }
    }

    @Test
    void swaggerUiAndConfigurationAreAvailableWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("Swagger UI")));
        mockMvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("/v3/api-docs"));
    }

    @Test
    void legacyAndDuplicateRoutesDoNotCreateOrders() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Routes User", "routes@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        User user = userRepository.findById(auth.userId()).orElseThrow();
        Book book = createReservationBook();
        cartService.addItem(user.getId(), new AddCartItemRequest(book.getId(), 1));

        for (String path : List.of("/api/auth/login", "/api/books", "/api/cart", "/api/orders",
                "/api/orders/checkout", "/api/v1/orders/checkout")) {
            mockMvc.perform(post(path).header("Authorization", "Bearer " + auth.token()))
                    .andExpect(status().is4xxClientError());
        }
        for (String path : List.of("/api/books", "/api/cart", "/api/orders")) {
            mockMvc.perform(get(path).header("Authorization", "Bearer " + auth.token()))
                    .andExpect(status().is4xxClientError());
        }
        for (String path : List.of("/api/v1/cart", "/api/v1/orders")) {
            int statusCode = mockMvc.perform(get(path)).andReturn().getResponse().getStatus();
            assertThat(statusCode).as(path).isIn(401, 403);
        }
        int paymentStatus = mockMvc.perform(post("/api/v1/orders/1/pay"))
                .andReturn().getResponse().getStatus();
        assertThat(paymentStatus).isIn(401, 403);

        assertThat(orderRepository.count()).isZero();
        assertThat(bookRepository.findById(book.getId()).orElseThrow().getStock()).isEqualTo(5);
        Integer remainingItems = transactionTemplate.execute(status ->
                cartRepository.findByUserId(user.getId()).orElseThrow().getItems().size());
        assertThat(remainingItems).isEqualTo(1);
    }

    @Test
    void emptyListEndpointsReturnEmptyPages() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Empty Paging User", "empty-paging@example.com", "password123"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        AuthResponse auth = objectMapper.readValue(objectMapper.readTree(response).path("data").toString(), AuthResponse.class);
        for (String path : List.of("/api/v1/books", "/api/v1/orders")) {
            mockMvc.perform(get(path).header("Authorization", "Bearer " + auth.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content").isEmpty())
                    .andExpect(jsonPath("$.data.page.totalElements").value(0))
                    .andExpect(jsonPath("$.data.page.totalPages").value(0));
        }
    }
}
