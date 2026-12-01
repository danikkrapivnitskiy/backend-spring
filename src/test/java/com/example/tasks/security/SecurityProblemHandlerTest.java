package com.example.tasks.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;

class SecurityProblemHandlerTest {

    @Test
    void forbiddenIsProblemJsonWithCodeAndCorrelationId() throws Exception {
        MDC.put("correlationId", "corr-12345678");
        try {
            MockHttpServletResponse response = new MockHttpServletResponse();
            new SecurityProblemHandler(JsonMapper.builder().build())
                    .handle(new MockHttpServletRequest(), response, new AccessDeniedException("x"));

            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(response.getContentType()).startsWith("application/problem+json");
            assertThat(response.getContentAsString())
                    .contains(
                            "\"code\":\"FORBIDDEN\"",
                            "\"correlationId\":\"corr-12345678\"",
                            "\"status\":403");
        } finally {
            MDC.remove("correlationId");
        }
    }
}
