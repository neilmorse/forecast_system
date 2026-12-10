package com.yt.gateway.config;

import com.yt.gateway.security.GatewayRateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.RequestRateLimiterGatewayFilterFactory;
import org.springframework.cloud.gateway.filter.factory.RequestRateLimiterGatewayFilterFactory.Config;
import org.springframework.cloud.gateway.filter.headers.HttpHeadersFilter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.util.unit.DataSize;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

@Configuration(proxyBeanMethods = false)
public class PublicRoutes {
    public static final String SESSION = "/api/session";
    private static final String SCOPE = "/api/scopes/{scopeId:[1-9][0-9]*}";
    private static final String IMPORT_BATCHES = SCOPE + "/import-batches";
    private static final String IMPORT_BATCH = IMPORT_BATCHES + "/{batchId:[1-9][0-9]*}";
    private static final String PUBLICATIONS = SCOPE + "/recruitment-publications";
    private static final String DATA_SERVICE = "lb://data-service";
    private static final Pattern IDENTITY_HEADER = Pattern.compile(
            "x-(?:forwarded-)?(?:user|roles?|scopes?)(?:-.*)?", Pattern.CASE_INSENSITIVE);

    // Implements: [REQ-01] [REQ-02] [AC-25] [AC-27], plan §3 forward only listed method/path pairs to discovered services.
    @Bean
    RouteLocator publicRouteLocator(RouteLocatorBuilder routes,
                                    RequestRateLimiterGatewayFilterFactory limits, GatewayRateLimiter rateLimiter,
                                    @Value("${import.upload.max-request-size:2MB}") String maxUploadSize) {
        long maxUploadBytes = DataSize.parse(maxUploadSize).toBytes();
        if (maxUploadBytes <= 0) {
            throw new IllegalArgumentException("上传请求上限须为正字节数");
        }
        GatewayFilter login = limits.apply(new Config().setRateLimiter(rateLimiter).setKeyResolver(rateLimiter::loginKey));
        GatewayFilter authenticated = limits.apply(new Config().setRateLimiter(rateLimiter).setKeyResolver(rateLimiter::protectedKey));
        return routes.routes()
                .route(GatewayRateLimiter.LOGIN_ROUTE, r -> r.method(POST).and().path(false, SESSION)
                        .filters(filters -> filters.filter(login)).uri("lb://user-service"))
                .route("session", r -> r.method(GET, DELETE).and().path(false, SESSION)
                        .filters(filters -> filters.filter(authenticated)).uri("lb://user-service"))
                .route("access-read", r -> r.method(GET).and().path(false, SCOPE + "/access/accounts", SCOPE + "/access/audit", SCOPE + "/access/login-audit")
                        .filters(filters -> filters.filter(authenticated)).uri("lb://user-service"))
                .route("account-create", r -> r.method(POST).and().path(false,SCOPE+"/access/accounts")
                        .filters(filters -> filters.filter(authenticated)).uri("lb://user-service"))
                .route("access-write", r -> r.method(PUT).and().path(false, SCOPE + "/access/accounts/{target:[1-9][0-9]*}")
                        .filters(filters -> filters.filter(authenticated)).uri("lb://user-service"))
                .route("publication-classification", r -> r.method(GET, PUT).and().path(false, PUBLICATIONS + "/{id:[1-9][0-9]*}/classification")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("course-catalog-read", r -> r.method(GET).and().path(false,SCOPE+"/course-systems",SCOPE+"/course-systems/{id:[1-9][0-9]*}/tags")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("course-catalog-write", r -> r.method(POST).and().path(false,SCOPE+"/course-systems",SCOPE+"/course-systems/{id:[1-9][0-9]*}/courses",
                        SCOPE+"/course-systems/{id:[1-9][0-9]*}/tags",SCOPE+"/courses/{id:[1-9][0-9]*}/drafts")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("course-report-read", r -> r.method(GET).and().path(false,SCOPE+"/suggestions",SCOPE+"/course-drafts",SCOPE+"/courses",
                        SCOPE+"/course-audit",SCOPE+"/reports",SCOPE+"/reports/export",SCOPE+"/reports/{id:[1-9][0-9]*}/pdf")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("suggestion-report-create", r -> r.method(POST).and().path(false,SCOPE+"/suggestions",SCOPE+"/reports")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("course-report-update", r -> r.method(PUT).and().path(false,SCOPE+"/suggestions/{id:[1-9][0-9]*}",SCOPE+"/course-drafts/{id:[1-9][0-9]*}",SCOPE+"/reports/{id:[1-9][0-9]*}")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("scheduled-read",r -> r.method(GET).and().path(false,SCOPE+"/scheduled-sources",SCOPE+"/scheduled-sources/{id:[1-9][0-9]*}/history")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("scheduled-config",r -> r.method(PUT).and().path(false,SCOPE+"/scheduled-sources/{id:[1-9][0-9]*}")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("scheduled-run",r -> r.method(POST).and().path(false,SCOPE+"/scheduled-sources/{id:[1-9][0-9]*}/runs")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("course-evidence-read", r -> r.method(GET).and().path(false,SCOPE+"/course-evidence/{id:[1-9][0-9]*}",SCOPE+"/course-model-grants",SCOPE+"/course-coverage")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("course-evidence-write", r -> r.method(PUT).and().path(false,SCOPE+"/course-model-grants/{id:[1-9][0-9]*}",SCOPE+"/course-coverage")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("course-proposal", r -> r.method(POST).and().path(false,SCOPE+"/course-drafts/{id:[1-9][0-9]*}/generate")
                        .filters(filters -> filters.filter(authenticated)).metadata("response-timeout", 115000).uri(DATA_SERVICE))
                .route("skill-dictionary",r -> r.method(GET,POST,PUT).and().path(false,SCOPE+"/skill-dictionary")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("skill-candidates", r -> r.method(GET, PUT).and().path(false,SCOPE+"/skill-candidates")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("model-inventory", r -> r.method(GET,POST).and().path(false,SCOPE+"/model-connections")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("model-inventory-write", r -> r.method(PUT).and().path(false,SCOPE+"/model-connections/{id:[1-9][0-9]*}",SCOPE+"/model-routing")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("model-config", r -> r.method(GET, PUT).and().path(false, SCOPE + "/model-config")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("model-extraction", r -> r.method(POST).and().path(false, SCOPE + "/analysis-tasks")
                        .filters(filters -> filters.filter(authenticated)).metadata("response-timeout", 215000).uri(DATA_SERVICE))
                .route("analysis-tasks", r -> r.method(GET).and().path(false, SCOPE + "/analysis-tasks")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("source-policy-read", r -> r.method(GET).and().path(false, SCOPE + "/source-policies", SCOPE + "/business-audit", SCOPE + "/model-audit")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("source-policy-write", r -> r.method(PUT).and().path(false, SCOPE + "/source-policies/{source:[1-9][0-9]*}")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("import-template", r -> r.method(GET).and().path(false, SCOPE + "/import-template")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("import-batches", r -> r.method(GET).and().path(false, IMPORT_BATCHES)
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("import-skill-tags", r -> r.method(POST).and().path(false, IMPORT_BATCH + "/skill-tags")
                        .filters(filters -> filters.filter(authenticated).filter(limitUpload(maxUploadBytes)))
                        .metadata("response-timeout", 115000).uri(DATA_SERVICE))
                .route("import-upload", r -> r.method(POST).and().path(false, IMPORT_BATCHES, IMPORT_BATCH + "/preview", IMPORT_BATCH + "/mapping")
                        .filters(filters -> filters.filter(authenticated).filter(limitUpload(maxUploadBytes))).uri(DATA_SERVICE))
                .route("import-mapping", r -> r.method(GET, PUT).and().path(false, IMPORT_BATCH + "/mapping")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("import-batch-results", r -> r.method(GET).and().path(false,
                        IMPORT_BATCH, IMPORT_BATCH + "/rows").filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("confirmations", r -> r.method(PUT).and().path(false,
                        IMPORT_BATCH + "/confirmations").filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("submit", r -> r.method(POST).and().path(false, IMPORT_BATCH + "/submit")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .route("recruitment-publications", r -> r.method(GET).and().path(false,
                        SCOPE + "/teaching-analysis", SCOPE + "/industry-analysis", PUBLICATIONS, PUBLICATIONS + "/{publicationId:[1-9][0-9]*}")
                        .filters(filters -> filters.filter(authenticated)).uri(DATA_SERVICE))
                .build();
    }

    // Implements: [AC-24]. Forward body buffers as they arrive and also bound requests without Content-Length.
    private static GatewayFilter limitUpload(long maxBytes) {
        return (exchange, chain) -> {
            ServerHttpRequest request = exchange.getRequest();
            if (request.getHeaders().getContentLength() > maxBytes) {
                return Mono.error(uploadTooLarge());
            }
            ServerHttpRequest limited = new ServerHttpRequestDecorator(request) {
                @Override
                public Flux<DataBuffer> getBody() {
                    return Flux.defer(() -> {
                        AtomicLong received = new AtomicLong();
                        return super.getBody().handle((buffer, output) -> {
                            if (received.addAndGet(buffer.readableByteCount()) > maxBytes) {
                                DataBufferUtils.release(buffer);
                                output.error(uploadTooLarge());
                            } else {
                                output.next(buffer);
                            }
                        });
                    });
                }
            };
            return chain.filter(exchange.mutate().request(limited).build());
        };
    }

    private static ResponseStatusException uploadTooLarge() {
        return new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "上传请求超过网关上限");
    }

    // Implements: [REQ-01] [AC-25], plan §4 remove incoming identity headers from the proxied request.
    @Bean
    HttpHeadersFilter clientIdentityHeaders() {
        return (headers, exchange) -> {
            HttpHeaders forwarded = new HttpHeaders();
            headers.forEach((name, values) -> {
                if (!IDENTITY_HEADER.matcher(name).matches()) {
                    forwarded.addAll(name, values);
                }
            });
            return forwarded;
        };
    }

    // Implements: [AC-25] [INV-07], plan §2 disable transport-level retries of write requests.
    @Bean
    HttpClientCustomizer noAutomaticReplay() {
        return client -> client.disableRetry(true);
    }
}
