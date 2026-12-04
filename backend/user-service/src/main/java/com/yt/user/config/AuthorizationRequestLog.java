package com.yt.user.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

// Implements: [AC-24] [AC-25] [INV-01] [ARCH-09].
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AuthorizationRequestLog extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(AuthorizationRequestLog.class);
    private static final Pattern REQUEST_ID =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"/internal/authorizations/check".equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long started = System.nanoTime();
        String forwarded = request.getHeader("X-Request-Id");
        String id = forwarded != null && REQUEST_ID.matcher(forwarded).matches() ? forwarded : UUID.randomUUID().toString();
        boolean completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            int status = completed || response.isCommitted() ? response.getStatus() : 500;
            LOG.info("service=user-service requestId={} result={} elapsedMs={}", id, status,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        }
    }
}
