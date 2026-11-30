package com.yt.gateway.web;

import org.reactivestreams.Publisher;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter implements WebFilter {
    static final String HEADER = "X-Request-Id";
    private static final String ATTRIBUTE = RequestIdFilter.class.getName() + ".requestId";
    private final GatewayErrorHandler errors;

    public RequestIdFilter(GatewayErrorHandler errors) {
        this.errors = errors;
    }

    // Implements: [AC-18] [AC-25] [ARCH-09]. Generate the ID before authentication or forwarding.
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String requestId = requestId(exchange);
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(HEADER, requestId);
            return Mono.empty();
        });
        ServerHttpResponseDecorator response = new ServerHttpResponseDecorator(exchange.getResponse()) {
            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                return needsErrorBody() ? errors.rewrite(getDelegate(), getRawStatusCode(), requestId, body)
                        : super.writeWith(body);
            }

            @Override
            public Mono<Void> writeAndFlushWith(Publisher<? extends Publisher<? extends DataBuffer>> body) {
                return needsErrorBody() ? writeWith(Flux.from(body).concatMap(Flux::from))
                        : super.writeAndFlushWith(body);
            }

            @Override
            public Mono<Void> setComplete() {
                return needsErrorBody() ? errors.write(getDelegate(), getRawStatusCode(), requestId)
                        : super.setComplete();
            }

            private boolean needsErrorBody() {
                Integer status = getRawStatusCode();
                return !isCommitted() && status != null && status >= 400 && status < 600;
            }
        };
        return chain.filter(exchange.mutate()
                .request(request -> request.headers(headers -> headers.set(HEADER, requestId)))
                .response(response).build());
    }

    static String requestId(ServerWebExchange exchange) {
        return (String) exchange.getAttributes().computeIfAbsent(ATTRIBUTE, ignored -> UUID.randomUUID().toString());
    }
}
