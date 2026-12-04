package com.yt.data.config;

import com.yt.data.web.RequestId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

// Implements: [AC-24] [AC-25] [INV-01] [ARCH-09].
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ImportRequestLog extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(ImportRequestLog.class);
    private static final String ATTRIBUTE = ImportRequestLog.class.getName() + ".trace";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/scopes/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long started = System.nanoTime();
        String id = RequestId.forRequest(request);
        Trace trace = new Trace();
        request.setAttribute(ATTRIBUTE, trace);
        boolean completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            int status = completed || response.isCommitted() ? response.getStatus() : 500;
            LOG.info("service=data-service requestId={} result={} batchId={} rows={} elapsedMs={} authorizationMs={} parseMs={}",
                    id, status, trace.batchId, trace.rows, elapsedMillis(System.nanoTime() - started),
                    elapsedMillis(trace.authorizationNanos), elapsedMillis(trace.parseNanos));
        }
    }

    public static void batch(long batchId, int rows) {
        Trace trace = current();
        if (trace != null) {
            trace.batchId = Long.toString(batchId);
            trace.rows = Integer.toString(rows);
        }
    }

    public static void authorization(long elapsedNanos) {
        Trace trace = current();
        if (trace != null) {
            trace.authorizationNanos = Math.max(trace.authorizationNanos, 0) + elapsedNanos;
        }
    }

    public static void parsing(long elapsedNanos) {
        Trace trace = current();
        if (trace != null) {
            trace.parseNanos = elapsedNanos;
        }
    }

    private static Trace current() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        return request == null ? null : (Trace) request.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
    }

    private static String elapsedMillis(long nanos) {
        return nanos < 0 ? "-" : Long.toString(TimeUnit.NANOSECONDS.toMillis(nanos));
    }

    private static final class Trace {
        private String batchId = "-";
        private String rows = "-";
        private long authorizationNanos = -1;
        private long parseNanos = -1;
    }
}
