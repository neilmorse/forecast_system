package com.yt.gateway.security;

import io.netty.util.NetUtil;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.cloud.gateway.filter.ratelimit.AbstractRateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter.Config;
import org.springframework.cloud.gateway.support.ConfigurationService;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

@Component
@Primary
public final class GatewayRateLimiter extends AbstractRateLimiter<Config> {
    public static final String LOGIN_ROUTE = "login";
    private static final String PROTECTED_BUCKET = "protected";

    private final ReactiveStringRedisTemplate redis;
    private final RedisScript<List<Long>> tokenBucket;
    private final String trustedProxyHost;

    public GatewayRateLimiter(ReactiveStringRedisTemplate redis,
                              @Qualifier(RedisRateLimiter.REDIS_SCRIPT_NAME) RedisScript<List<Long>> tokenBucket,
                              ConfigurationService configurationService, Environment environment,
                              @Value("${gateway.rate-limit.trusted-proxy-host:}") String trustedProxyHost) {
        super(Config.class, "gateway-rate-limiter", configurationService);
        this.redis = redis;
        this.tokenBucket = tokenBucket;
        this.trustedProxyHost = trustedProxyHost.trim();
        Binder settings = Binder.get(environment);
        getConfig().put(LOGIN_ROUTE, bucketConfig(settings, "gateway.rate-limit.login"));
        getConfig().put(PROTECTED_BUCKET, bucketConfig(settings, "gateway.rate-limit.protected"));
    }

    // Implements: [REQ-01] [AC-25]. Redis failures propagate as dependency errors.
    @Override
    public Mono<Response> isAllowed(String routeId, String id) {
        String bucket = LOGIN_ROUTE.equals(routeId) ? LOGIN_ROUTE : PROTECTED_BUCKET;
        Config config = getConfig().get(bucket);
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(id.getBytes(StandardCharsets.UTF_8));
        String prefix = "gateway_rate_limit.{" + bucket + ":" + key + "}";
        List<String> keys = Arrays.asList(prefix + ".tokens", prefix + ".timestamp");
        List<String> arguments = Arrays.asList(Integer.toString(config.getReplenishRate()),
                Integer.toString(config.getBurstCapacity()), "", Integer.toString(config.getRequestedTokens()));

        return Mono.defer(() -> redis.execute(tokenBucket, keys, arguments).single())
                .map(result -> {
                    if (result.size() != 2 || (!Long.valueOf(0).equals(result.get(0)) && !Long.valueOf(1).equals(result.get(0)))) {
                        throw new IllegalStateException("Redis 令牌桶结果无效");
                    }
                    return new Response(result.get(0) == 1L, Collections.emptyMap());
                })
                .onErrorMap(failure -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "限流依赖不可用", failure));
    }

    // Implements: [REQ-01] [AC-25]. Honor the single address supplied by the configured proxy only.
    public Mono<String> loginKey(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote == null || remote.getAddress() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "无法确定连接来源"));
        }
        InetAddress peer = remote.getAddress();
        List<String> forwarded = exchange.getRequest().getHeaders().get("X-Forwarded-For");
        if (trustedProxyHost.isEmpty() || forwarded == null || forwarded.size() != 1) {
            return Mono.just(peer.getHostAddress());
        }
        InetAddress client = NetUtil.createInetAddressFromIpAddressString(forwarded.get(0).trim());
        if (client == null) {
            return Mono.just(peer.getHostAddress());
        }
        return Mono.fromCallable(() -> Arrays.asList(InetAddress.getAllByName(trustedProxyHost)).contains(peer)
                        ? client.getHostAddress() : peer.getHostAddress())
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorMap(UnknownHostException.class,
                        failure -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "可信代理无法解析", failure));
    }

    // Implements: [REQ-01] [AC-25]. Token refresh and route changes retain the verified subject's bucket.
    public Mono<String> protectedKey(ServerWebExchange exchange) {
        return exchange.getPrincipal().ofType(JwtAuthenticationToken.class)
                .flatMap(authentication -> Mono.justOrEmpty(authentication.getToken().getSubject()))
                .filter(subject -> !subject.trim().isEmpty())
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "缺少已验证用户标识")));
    }

    private static Config bucketConfig(Binder settings, String property) {
        Config config = settings.bind(property, Config.class).orElseThrow(
                () -> new IllegalArgumentException("缺少网关限流配置 " + property));
        if (config.getReplenishRate() <= 0 || config.getRequestedTokens() <= 0
                || config.getBurstCapacity() < Math.max(config.getReplenishRate(), config.getRequestedTokens())) {
            throw new IllegalArgumentException("网关限流补充速率、令牌消耗量或桶容量无效 " + property);
        }
        return config;
    }
}
