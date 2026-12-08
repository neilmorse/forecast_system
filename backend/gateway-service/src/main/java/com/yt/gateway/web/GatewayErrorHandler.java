package com.yt.gateway.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.PrematureCloseException;

import java.io.IOException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.TimeoutException;

@Component
@Order(-2)
public class GatewayErrorHandler implements ErrorWebExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(GatewayErrorHandler.class);
    private static final int MAX_ERROR_BYTES = 256 * 1024;
    private final ObjectMapper json;

    public GatewayErrorHandler(ObjectMapper json) {
        this.json = json;
    }

    // Implements: [AC-18] [AC-25] [ARCH-09]
    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(failure);
        }
        int status = status(failure);
        String requestId = RequestIdFilter.requestId(exchange);
        if (status >= 500) {
            LOG.warn("网关请求处理失败，requestId={}，status={}，exception={}",
                    requestId, status, failure.getClass().getName());
        }
        return write(response, status, requestId);
    }

    Mono<Void> write(ServerHttpResponse response, int status, String requestId) {
        return write(response, status, requestId, NullNode.getInstance());
    }

    // Implements: [AC-18] [AC-25]. Keep only controlled fields; transport failures still reach handle().
    Mono<Void> rewrite(ServerHttpResponse response, int status, String requestId, Publisher<? extends DataBuffer> body) {
        return DataBufferUtils.join(Flux.from(body), MAX_ERROR_BYTES)
                .map(this::read)
                .defaultIfEmpty(NullNode.getInstance())
                .onErrorReturn(DataBufferLimitException.class, NullNode.getInstance())
                .flatMap(payload -> write(response, status, requestId, payload));
    }

    private JsonNode read(DataBuffer buffer) {
        try {
            byte[] bytes = new byte[buffer.readableByteCount()];
            buffer.read(bytes);
            JsonNode value = json.readTree(bytes);
            return value != null && value.isObject() ? value : NullNode.getInstance();
        } catch (IOException malformed) {
            return NullNode.getInstance();
        } finally {
            DataBufferUtils.release(buffer);
        }
    }

    private Mono<Void> write(ServerHttpResponse response, int status, String requestId, JsonNode downstream) {
        ObjectNode payload = publicError(status, requestId, downstream);
        byte[] bytes;
        try {
            bytes = json.writeValueAsBytes(payload);
        } catch (JsonProcessingException failure) {
            return Mono.error(failure);
        }
        response.setRawStatusCode(status);
        HttpHeaders headers = response.getHeaders();
        headers.set(RequestIdFilter.HEADER, requestId);
        headers.remove(HttpHeaders.CONTENT_ENCODING);
        headers.remove(HttpHeaders.TRANSFER_ENCODING);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setContentLength(bytes.length);
        return response.writeWith(Mono.fromSupplier(() -> response.bufferFactory().wrap(bytes)));
    }

    private ObjectNode publicError(int status, String requestId, JsonNode downstream) {
        HttpStatus http = HttpStatus.resolve(status);
        ObjectNode payload = json.createObjectNode();
        payload.put("code", http == null ? "HTTP_" + status : http.name());
        payload.put("message", http == null ? "请求处理失败" : http.getReasonPhrase());
        payload.put("requestId", requestId);
        ArrayNode issues = payload.putArray("issues");

        boolean actionable = status == 400 || status == 409 || status == 413 || status == 415 || status == 422;
        if (actionable && nonblankText(downstream.path("code")) && nonblankText(downstream.path("message"))) {
            payload.set("code", downstream.path("code"));
            payload.set("message", downstream.path("message"));
            JsonNode batchId = downstream.path("batchId");
            if ((status == 409 || status == 422) && batchId.isTextual()
                    && batchId.textValue().matches("[1-9][0-9]{0,18}")) {
                payload.set("batchId", batchId);
            }
            JsonNode suppliedIssues = downstream.path("issues");
            if (suppliedIssues.isArray()) {
                suppliedIssues.forEach(issue -> addPublicIssue(issues, issue));
            }
        }
        return payload;
    }

    private void addPublicIssue(ArrayNode issues, JsonNode issue) {
        if (!nonblankText(issue.path("code")) || !nonblankText(issue.path("message"))) {
            return;
        }
        ObjectNode projected = issues.addObject();
        projected.set("code", issue.path("code"));
        projected.set("message", issue.path("message"));
        JsonNode row = issue.path("rowNumber");
        if (row.isIntegralNumber() && row.canConvertToInt() && row.intValue() > 0) {
            projected.set("rowNumber", row);
        }
        // Implements: [REQ-02] [AC-27]. Keep the source position of each conflicting column.
        JsonNode sourceIndex = issue.path("sourceIndex");
        if (sourceIndex.isIntegralNumber() && sourceIndex.canConvertToInt() && sourceIndex.intValue() > 0) {
            projected.set("sourceIndex", sourceIndex);
        }
        if (nonblankText(issue.path("field"))) {
            projected.set("field", issue.path("field"));
        }
    }

    private static boolean nonblankText(JsonNode node) {
        return node.isTextual() && !node.textValue().trim().isEmpty();
    }

    private static int status(Throwable failure) {
        if (failure instanceof ResponseStatusException) {
            int code = ((ResponseStatusException) failure).getRawStatusCode();
            return code == HttpStatus.GATEWAY_TIMEOUT.value() || code == HttpStatus.BAD_GATEWAY.value()
                    ? HttpStatus.SERVICE_UNAVAILABLE.value() : code;
        }
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof TimeoutException || cause instanceof io.netty.handler.timeout.TimeoutException
                    || cause instanceof SocketTimeoutException || cause instanceof SocketException
                    || cause instanceof UnknownHostException
                    || cause instanceof PrematureCloseException || cause instanceof ClosedChannelException) {
                return HttpStatus.SERVICE_UNAVAILABLE.value();
            }
        }
        return HttpStatus.INTERNAL_SERVER_ERROR.value();
    }
}
