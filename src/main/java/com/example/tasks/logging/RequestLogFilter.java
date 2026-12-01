package com.example.tasks.logging;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * One INFO line per request: method, path (no query string), status, duration, {@code sub}; the
 * correlation id comes from the MDC.
 *
 * <p>Order: right after {@link CorrelationIdFilter} and before the security chain (order -100).
 * Being outside security means requests it rejects (401) are logged too; being inside the
 * correlation filter means the MDC id is still set when the line is written. A request is logged
 * once: normally after the first pass; if sendError was called, after the ERROR dispatch instead
 * (that dispatch decides the final status).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestLogFilter extends OncePerRequestFilter {

    private static final String START_ATTRIBUTE = RequestLogFilter.class.getName() + ".START";

    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    // Security clears the SecurityContextHolder before control returns here, but the bearer filter
    // also stores the context as a request attribute, which this repository reads
    private final RequestAttributeSecurityContextRepository contexts =
            new RequestAttributeSecurityContextRepository();

    // Needed to see the final status of requests that end in sendError (see below)
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Long deferredStart = (Long) request.getAttribute(START_ATTRIBUTE);
        if (deferredStart != null) {
            // ERROR dispatch of a request whose first pass called sendError: the final status is
            // known only now
            try {
                chain.doFilter(request, response);
            } finally {
                log(request, response.getStatus(), deferredStart);
            }
            return;
        }
        long start = System.nanoTime();
        SendErrorTracker tracked = new SendErrorTracker(response);
        // An exception escaping the chain becomes a 500 in the container; the response status is
        // not set yet
        int status = 500;
        try {
            chain.doFilter(request, tracked);
            status = response.getStatus();
        } finally {
            if (tracked.sendErrorCalled) {
                // The container re-dispatches to /error and security may change the status (e.g.
                // 400 -> 401):
                // log once, at the end of that dispatch
                request.setAttribute(START_ATTRIBUTE, start);
            } else {
                log(request, status, start);
            }
        }
    }

    private void log(HttpServletRequest request, int status, long startNanos) {
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        // During the ERROR dispatch getRequestURI() is /error; the original path is in an attribute
        String uri =
                request.getDispatcherType() == DispatcherType.ERROR
                        ? (String) request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI)
                        : request.getRequestURI();
        LOG.info(
                "{} {} -> {} in {} ms sub={}",
                request.getMethod(),
                sanitize(uri),
                status,
                millis,
                sanitize(subject(request)));
    }

    private static final class SendErrorTracker extends HttpServletResponseWrapper {

        boolean sendErrorCalled;

        SendErrorTracker(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void sendError(int statusCode) throws IOException {
            sendErrorCalled = true;
            super.sendError(statusCode);
        }

        @Override
        public void sendError(int statusCode, String message) throws IOException {
            sendErrorCalled = true;
            super.sendError(statusCode, message);
        }
    }

    private String subject(HttpServletRequest request) {
        SecurityContext context = contexts.loadDeferredContext(request).get();
        Authentication authentication = context == null ? null : context.getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                ? authentication.getName()
                : "-";
    }

    // Path and sub are client-influenced: no control characters may reach the log (log forging)
    static String sanitize(String value) {
        if (value == null) {
            return "-";
        }
        StringBuilder out = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            out.append(Character.isISOControl(character) ? '_' : character);
        }
        return out.toString();
    }
}
