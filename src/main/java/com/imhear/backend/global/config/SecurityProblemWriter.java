package com.imhear.backend.global.config;

import com.imhear.backend.global.error.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.ServletWebRequest;
import tools.jackson.databind.ObjectMapper;

/** 필터 오류도 MVC와 같은 안전한 ProblemDetail·추적 ID 계약을 사용한다. */
@Component
public final class SecurityProblemWriter {
    private final ObjectMapper mapper;

    public SecurityProblemWriter(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public void write(ApiProblemType code, Exception error, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        var entity = ApiProblems.response(code, error, new ServletWebRequest(request, response));
        if (entity == null) {
            return;
        }
        response.setStatus(entity.getStatusCode().value());
        entity.getHeaders().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        mapper.writeValue(response.getOutputStream(), entity.getBody());
    }
}
