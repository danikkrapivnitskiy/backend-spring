package com.example.tasks.exception;

import com.example.tasks.logging.CorrelationIdFilter;
import jakarta.validation.ConstraintViolationException;
import java.sql.SQLTransientConnectionException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.NestedRuntimeException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.exc.InvalidFormatException;

/** The single place that turns exceptions into RFC 9457 problem details. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** One element of the {@code errors} property of a validation problem. */
    public record FieldViolation(String field, String message) {}

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> onBeanValidation(MethodArgumentNotValidException ex) {
        List<FieldViolation> errors =
                ex.getBindingResult().getAllErrors().stream()
                        .map(error ->
                                new FieldViolation(
                                        error instanceof FieldError fieldError
                                                ? fieldError.getField()
                                                : error.getObjectName(),
                                        error.getDefaultMessage()))
                        .toList();
        return validation(errors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ProblemDetail> onMethodValidation(HandlerMethodValidationException ex) {
        List<FieldViolation> errors =
                ex.getParameterValidationResults().stream()
                        .flatMap(result ->
                                result.getResolvableErrors().stream()
                                        .map(error ->
                                                new FieldViolation(
                                                        result.getMethodParameter()
                                                                .getParameterName(),
                                                        error.getDefaultMessage())))
                        .toList();
        return validation(errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemDetail> onConstraintViolation(ConstraintViolationException ex) {
        List<FieldViolation> errors =
                ex.getConstraintViolations().stream()
                        .map(violation ->
                                new FieldViolation(
                                        lastNode(violation.getPropertyPath().toString()),
                                        violation.getMessage()))
                        .toList();
        return validation(errors);
    }

    @ExceptionHandler(InvalidPageRequestException.class)
    ResponseEntity<ProblemDetail> onInvalidPageRequest(InvalidPageRequestException ex) {
        return validation(List.of(new FieldViolation(ex.field(), ex.getMessage())));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> onTypeMismatch(MethodArgumentTypeMismatchException ex) {
        Class<?> type = ex.getRequiredType();
        String expected = type == null ? "the expected type" : type.getSimpleName();
        return validation(List.of(new FieldViolation(ex.getName(), "must be a valid " + expected)));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ProblemDetail> onMissingParameter(MissingServletRequestParameterException ex) {
        return validation(List.of(new FieldViolation(ex.getParameterName(), "is required")));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> onUnreadable(HttpMessageNotReadableException ex) {
        // Never echo parser internals; name the field only when Jackson tells us which one failed
        String detail = "Request body is missing or malformed";
        if (ex.getCause() instanceof InvalidFormatException ife && !ife.getPath().isEmpty()) {
            String field = ife.getPath().getLast().getPropertyName();
            if (field != null) {
                detail = "Field '" + field + "' has an invalid value";
            }
        }
        return clientError(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", detail, ex);
    }

    @ExceptionHandler(InvalidDueDateException.class)
    ResponseEntity<ProblemDetail> onInvalidDueDate(InvalidDueDateException ex) {
        return clientError(HttpStatus.BAD_REQUEST, ex);
    }

    @ExceptionHandler(InvalidIdempotencyKeyException.class)
    ResponseEntity<ProblemDetail> onInvalidIdempotencyKey(InvalidIdempotencyKeyException ex) {
        return validation(List.of(new FieldViolation("Idempotency-Key", ex.getMessage())));
    }

    @ExceptionHandler(MissingIdempotencyKeyException.class)
    ResponseEntity<ProblemDetail> onMissingIdempotencyKey(MissingIdempotencyKeyException ex) {
        return clientError(HttpStatus.BAD_REQUEST, ex);
    }

    @ExceptionHandler(TaskNotFoundException.class)
    ResponseEntity<ProblemDetail> onTaskNotFound(TaskNotFoundException ex) {
        return clientError(HttpStatus.NOT_FOUND, ex);
    }

    @ExceptionHandler(CategoryNotFoundException.class)
    ResponseEntity<ProblemDetail> onCategoryNotFound(CategoryNotFoundException ex) {
        return clientError(HttpStatus.NOT_FOUND, ex);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ProblemDetail> onUnknownRoute(NoResourceFoundException ex) {
        return clientError(HttpStatus.NOT_FOUND, "NOT_FOUND", "No resource at this path", ex);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ProblemDetail> onMethodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return withHeadersOf(
                ex,
                clientError(
                        HttpStatus.METHOD_NOT_ALLOWED,
                        "METHOD_NOT_ALLOWED",
                        "Method not supported here",
                        ex));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ProblemDetail> onUnsupportedMediaType(HttpMediaTypeNotSupportedException ex) {
        return withHeadersOf(
                ex,
                clientError(
                        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                        "UNSUPPORTED_MEDIA_TYPE",
                        "Content type is not supported",
                        ex));
    }

    // Not part of the error table in docs/04; without it a bad Accept header would surface as a
    // misleading 500
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<ProblemDetail> onNotAcceptable(HttpMediaTypeNotAcceptableException ex) {
        return clientError(
                HttpStatus.NOT_ACCEPTABLE,
                "NOT_ACCEPTABLE",
                "Requested media type is not available",
                ex);
    }

    @ExceptionHandler(InvalidStatusTransitionException.class)
    ResponseEntity<ProblemDetail> onInvalidTransition(InvalidStatusTransitionException ex) {
        return clientError(HttpStatus.CONFLICT, ex);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> onLostRace(OptimisticLockingFailureException ex) {
        return clientError(
                HttpStatus.CONFLICT,
                "CONCURRENT_MODIFICATION",
                "The resource was modified concurrently; reload it and retry",
                ex);
    }

    @ExceptionHandler(PreconditionFailedException.class)
    ResponseEntity<ProblemDetail> onPreconditionFailed(PreconditionFailedException ex) {
        return clientError(HttpStatus.PRECONDITION_FAILED, ex);
    }

    @ExceptionHandler(IdempotencyKeyReuseException.class)
    ResponseEntity<ProblemDetail> onKeyReuse(IdempotencyKeyReuseException ex) {
        return clientError(HttpStatus.UNPROCESSABLE_CONTENT, ex);
    }

    @ExceptionHandler(IdempotencyInProgressException.class)
    ResponseEntity<ProblemDetail> onIdempotencyInProgress(IdempotencyInProgressException ex) {
        ResponseEntity<ProblemDetail> response = clientError(HttpStatus.CONFLICT, ex);
        return ResponseEntity.status(response.getStatusCode())
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(response.getBody());
    }

    /**
     * Pool exhaustion: Hikari gives up after connection-timeout with a
     * SQLTransientConnectionException. Only that cause becomes 503; any other
     * transaction/connection failure stays a 500.
     */
    @ExceptionHandler({
        CannotCreateTransactionException.class,
        CannotGetJdbcConnectionException.class
    })
    ResponseEntity<ProblemDetail> onConnectionUnavailable(NestedRuntimeException ex) {
        if (ex.contains(SQLTransientConnectionException.class)) {
            log.error("Database connection could not be acquired", ex);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .header(HttpHeaders.RETRY_AFTER, "1")
                    .body(
                            body(
                                            HttpStatus.SERVICE_UNAVAILABLE,
                                            "SERVICE_UNAVAILABLE",
                                            "The service is temporarily overloaded; retry shortly",
                                            null)
                                    .getBody());
        }
        return onUnexpected(ex);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> onUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return body(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Unexpected server error",
                null);
    }

    private ResponseEntity<ProblemDetail> validation(List<FieldViolation> errors) {
        log.warn(
                "{} VALIDATION_FAILED ({} violation(s))",
                HttpStatus.BAD_REQUEST.value(),
                errors.size());
        log.debug("Validation violations: {}", errors);
        return body(
                HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed", errors);
    }

    private ResponseEntity<ProblemDetail> clientError(HttpStatus status, ApplicationException ex) {
        return clientError(status, ex.code(), ex.getMessage(), ex);
    }

    private ResponseEntity<ProblemDetail> clientError(
            HttpStatus status, String code, String detail, Exception ex) {
        // WARN carries only server-controlled values: messages can echo client input or SQL.
        // The full message is DEBUG-only; a stack trace per 4xx is noise.
        log.warn("{} {} ({})", status.value(), code, ex.getClass().getSimpleName());
        log.debug("Client error detail: {}", ex.getMessage());
        return body(status, code, detail, null);
    }

    private ResponseEntity<ProblemDetail> body(
            HttpStatus status, String code, String detail, List<FieldViolation> errors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        problem.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
        if (errors != null) {
            problem.setProperty("errors", errors);
        }
        return ResponseEntity.status(status).body(problem);
    }

    // Keeps headers like Allow / Accept that Spring computes for these errors
    private ResponseEntity<ProblemDetail> withHeadersOf(
            ErrorResponse ex, ResponseEntity<ProblemDetail> response) {
        return ResponseEntity.status(response.getStatusCode())
                .headers(ex.getHeaders())
                .body(response.getBody());
    }

    private static String lastNode(String path) {
        return path.substring(path.lastIndexOf('.') + 1);
    }
}
