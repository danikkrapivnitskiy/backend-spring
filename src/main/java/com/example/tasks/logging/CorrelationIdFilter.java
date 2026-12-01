package com.example.tasks.logging;

import com.example.tasks.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Puts a correlation id into the MDC and the response header for every request. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String MDC_KEY = "correlationId";

    private static final String REQUEST_ATTRIBUTE = CorrelationIdFilter.class.getName() + ".ID";

    // Client-supplied value ends up in logs and headers: restrict it to a safe alphabet
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    private final String headerName;

    public CorrelationIdFilter(AppProperties properties) {
        this.headerName = properties.observability().correlationHeader();
    }

    // Security 401s are re-dispatched to /error; without this the id would be null there
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // The first pass stores the id so the ERROR dispatch reuses it instead of generating a new
        // one
        String id = (String) request.getAttribute(REQUEST_ATTRIBUTE);
        if (id == null) {
            String incoming = request.getHeader(headerName);
            id =
                    incoming != null && VALID.matcher(incoming).matches()
                            ? incoming
                            : UUID.randomUUID().toString();
            request.setAttribute(REQUEST_ATTRIBUTE, id);
        }
        MDC.put(MDC_KEY, id);
        response.setHeader(headerName, id);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }
}
