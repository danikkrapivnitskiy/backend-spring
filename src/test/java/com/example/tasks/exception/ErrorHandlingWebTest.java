package com.example.tasks.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.config.AppConfig;
import com.example.tasks.security.OwnerContextWebConfig;
import com.example.tasks.security.SecurityConfig;
import com.example.tasks.support.ErrorTestController;
import com.example.tasks.support.ValidatedErrorTestController;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Epic("Task service")
@Feature("Error handling")
@Story("RFC 9457 problem responses")
@WebMvcTest(controllers = {ErrorTestController.class, ValidatedErrorTestController.class})
@Import({
    ErrorTestController.class,
    ValidatedErrorTestController.class,
    AppConfig.class,
    SecurityConfig.class,
    OwnerContextWebConfig.class,
    ErrorHandlingWebTest.AuthenticatedRequests.class
})
@ActiveProfiles("test")
class ErrorHandlingWebTest {

    /**
     * Real security is active; every request carries a valid JWT so these tests stay about error
     * mapping.
     */
    @TestConfiguration
    static class AuthenticatedRequests {
        @Bean
        MockMvcBuilderCustomizer authenticatedByDefault() {
            return builder -> builder.defaultRequest(get("/").with(jwt()));
        }
    }

    @Autowired MockMvc mvc;

    private ResultActions assertProblem(ResultActions result, int status, String code)
            throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.correlationId").value(notNullValue()));
    }

    @ParameterizedTest
    @CsvSource({
        "task-not-found,404,TASK_NOT_FOUND",
        "category-not-found,404,CATEGORY_NOT_FOUND",
        "invalid-transition,409,INVALID_STATUS_TRANSITION",
        "invalid-due-date,400,INVALID_DUE_DATE",
        "missing-key,400,IDEMPOTENCY_KEY_REQUIRED",
        "key-reuse,422,IDEMPOTENCY_KEY_REUSED",
        "precondition,412,PRECONDITION_FAILED",
        "optimistic,409,CONCURRENT_MODIFICATION"
    })
    void applicationExceptionsMapToStatusAndCode(String kind, int status, String code)
            throws Exception {
        assertProblem(mvc.perform(get("/test/throw/" + kind)), status, code)
                .andExpect(content().string(not(containsString("secret_column"))));
    }

    @Test
    void idempotencyInProgressIs409WithRetryAfter() throws Exception {
        assertProblem(mvc.perform(get("/test/throw/in-progress")), 409, "IDEMPOTENCY_IN_PROGRESS")
                .andExpect(header().string("Retry-After", "1"));
    }

    @Test
    void unexpectedErrorIsGeneric500WithoutLeaks() throws Exception {
        assertProblem(mvc.perform(get("/test/throw/boom")), 500, "INTERNAL_ERROR")
                .andExpect(jsonPath("$.detail").value("Unexpected server error"))
                .andExpect(content().string(not(containsString("select * from task"))))
                .andExpect(content().string(not(containsString("IllegalStateException"))))
                .andExpect(content().string(not(containsString("at com.example"))));
    }

    @Test
    void beanValidationListsFieldErrors() throws Exception {
        assertProblem(
                        mvc.perform(
                                post("/test/body")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"title\":\" \"}")),
                        400,
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("title"))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }

    @Test
    void parameterValidationListsFieldErrors() throws Exception {
        assertProblem(mvc.perform(get("/test/param").param("size", "0")), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    void classLevelConstraintViolationIsValidationFailed() throws Exception {
        assertProblem(
                        mvc.perform(get("/test/constraint").param("size", "0")),
                        400,
                        "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    void missingRequiredParameterIsValidationFailed() throws Exception {
        assertProblem(mvc.perform(get("/test/constraint")), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    void malformedUuidInPathIsValidationFailed() throws Exception {
        assertProblem(mvc.perform(get("/test/uuid/not-a-uuid")), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[0].field").value("id"));
    }

    @Test
    void malformedJsonIsMalformedRequest() throws Exception {
        assertProblem(
                        mvc.perform(
                                post("/test/body")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{not json")),
                        400,
                        "MALFORMED_REQUEST")
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(content().string(not(containsString("Unexpected character"))));
    }

    @Test
    void unknownEnumValueIsMalformedRequest() throws Exception {
        assertProblem(
                        mvc.perform(
                                post("/test/enum")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"color\":\"PURPLE\"}")),
                        400,
                        "MALFORMED_REQUEST")
                .andExpect(jsonPath("$.detail").value("Field 'color' has an invalid value"));
    }

    @Test
    void unknownRouteIs404NotFound() throws Exception {
        assertProblem(mvc.perform(get("/no/such/route")), 404, "NOT_FOUND");
    }

    @Test
    void wrongMethodIs405WithAllowHeader() throws Exception {
        assertProblem(mvc.perform(post("/test/json")), 405, "METHOD_NOT_ALLOWED")
                .andExpect(header().string("Allow", containsString("GET")));
    }

    @Test
    void unsupportedMediaTypeIs415() throws Exception {
        assertProblem(
                mvc.perform(post("/test/enum").contentType(MediaType.TEXT_PLAIN).content("x")),
                415,
                "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void unacceptableMediaTypeIs406() throws Exception {
        assertProblem(
                mvc.perform(get("/test/json").accept(MediaType.APPLICATION_XML)),
                406,
                "NOT_ACCEPTABLE");
    }

    @Test
    void generatedCorrelationIdIsInBodyAndHeader() throws Exception {
        String uuid = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
        mvc.perform(get("/test/throw/task-not-found"))
                .andExpect(header().string("X-Correlation-Id", matchesPattern(uuid)))
                .andExpect(jsonPath("$.correlationId").value(matchesPattern(uuid)));
    }

    @Test
    void validIncomingCorrelationIdIsEchoed() throws Exception {
        mvc.perform(get("/test/throw/task-not-found").header("X-Correlation-Id", "abc-12345678"))
                .andExpect(header().string("X-Correlation-Id", "abc-12345678"))
                .andExpect(jsonPath("$.correlationId").value("abc-12345678"));
    }

    @ParameterizedTest
    @CsvSource({
        "short",
        "has spaces in it ok",
        "bad_chars_here!!",
        "x'; drop table--",
        // 65 characters: one over the limit
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    })
    void invalidIncomingCorrelationIdIsReplaced(String bad) throws Exception {
        mvc.perform(get("/test/throw/task-not-found").header("X-Correlation-Id", bad))
                .andExpect(header().string("X-Correlation-Id", not(bad)))
                .andExpect(jsonPath("$.correlationId").value(not(bad)));
    }

    @Test
    void mdcIsClearedAfterRequest() throws Exception {
        mvc.perform(get("/test/throw/task-not-found"));
        org.assertj.core.api.Assertions.assertThat(org.slf4j.MDC.get("correlationId")).isNull();
    }
}
