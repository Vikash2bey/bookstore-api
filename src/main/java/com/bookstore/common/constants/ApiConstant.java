package com.bookstore.common.constants;

public final class ApiConstant {
    private ApiConstant() {
    }

    public static final String API_V1 = "/api/v1";

    public static final String AUTH = API_V1 + "/auth";
    public static final String AUTH_REGISTER = "/register";
    public static final String AUTH_LOGIN = "/login";

    public static final String BOOKS = API_V1 + "/books";
    public static final String CART = API_V1 + "/cart";
    public static final String ORDERS = API_V1 + "/orders";

    public static final String H2_CONSOLE = "/h2-console/**";
    public static final String SWAGGER_UI_HTML = "/swagger-ui.html";
    public static final String SWAGGER_UI = "/swagger-ui/**";
    public static final String API_DOCS = "/v3/api-docs";
    public static final String API_DOCS_ALL = "/v3/api-docs/**";

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
}