package com.yt.gateway.config;

import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.cloud.gateway.filter.headers.HttpHeadersFilter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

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

    // Implements: [REQ-01] [AC-25], plan §3 forward only listed method/path pairs to discovered services.
    @Bean
    RouteLocator publicRouteLocator(RouteLocatorBuilder routes) {
        return routes.routes()
                .route("session", r -> r.method(GET, POST, DELETE).and().path(false, SESSION).uri("lb://user-service"))
                .route("import-batches", r -> r.method(GET, POST).and().path(false, IMPORT_BATCHES).uri(DATA_SERVICE))
                .route("import-batch-results", r -> r.method(GET).and().path(false,
                        IMPORT_BATCH, IMPORT_BATCH + "/rows").uri(DATA_SERVICE))
                .route("confirmations", r -> r.method(PUT).and().path(false,
                        IMPORT_BATCH + "/confirmations").uri(DATA_SERVICE))
                .route("submit", r -> r.method(POST).and().path(false, IMPORT_BATCH + "/submit").uri(DATA_SERVICE))
                .route("recruitment-publications", r -> r.method(GET).and().path(false,
                        PUBLICATIONS, PUBLICATIONS + "/{publicationId:[1-9][0-9]*}").uri(DATA_SERVICE))
                .build();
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
