package io.github.alexbosch3000.tasktracker.platform;

import io.opentelemetry.api.trace.Span;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Links an answer to its log lines. The OpenTelemetry agent does it when it is attached. An instance without a
 * monitoring stack runs without the agent: this filter then gives an identifier of the same form to each request.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class TraceId extends OncePerRequestFilter {

    /** Name of the field in ECS logs. docker-entrypoint.sh gives the same name to the agent. */
    private static final String FIELD = "trace.id";
    private static final String ATTRIBUTE = TraceId.class.getName();

    static String current() {
        var span = Span.current().getSpanContext();
        return span.isValid() ? span.getTraceId() : MDC.get(FIELD);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (Span.current().getSpanContext().isValid()) {
            chain.doFilter(request, response);
            return;
        }
        if (request.getAttribute(ATTRIBUTE) == null) {
            request.setAttribute(ATTRIBUTE, UUID.randomUUID().toString().replace("-", ""));
        }
        try (var ignored = MDC.putCloseable(FIELD, (String) request.getAttribute(ATTRIBUTE))) {
            chain.doFilter(request, response);
        }
    }

    /** The answer to a refused request is written by an error dispatch, which keeps the identifier of the request. */
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }
}
