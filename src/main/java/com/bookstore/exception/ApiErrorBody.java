package com.bookstore.exception;

import org.springframework.http.HttpStatusCode;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ApiErrorBody {

    private ApiErrorBody() {
    }

    public static Map<String, Object> create(HttpStatusCode status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("code", code);
        body.put("message", message);
        return body;
    }
}
