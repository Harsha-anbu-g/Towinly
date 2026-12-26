package com.towinly.common.words;

import com.towinly.common.dto.ErrorResponse;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** Every refusal leaves in the language the person picked. */
@RestControllerAdvice
public class RefusalsInTheirLanguage implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converter) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType type,
            Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request, ServerHttpResponse response) {
        if (!(body instanceof ErrorResponse refusal)) return body;
        String language = ServerWords.languageOf(request.getHeaders().getFirst(HttpHeaders.ACCEPT_LANGUAGE));
        return new ErrorResponse(ServerWords.in(language, refusal.getMessage()),
                refusal.getStatus(), refusal.getTimestamp(), refusal.getCode());
    }
}
