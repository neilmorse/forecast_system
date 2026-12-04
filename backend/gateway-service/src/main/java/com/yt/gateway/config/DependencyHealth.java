package com.yt.gateway.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.ReactiveHealthIndicator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

// Implements: [AC-02] [AC-25] [ARCH-08] [ARCH-09].
@Component("nacosDiscoveryHealthIndicator")
public class DependencyHealth implements ReactiveHealthIndicator {
    private final ObjectProvider<ServiceDiscovery> discovery;

    public DependencyHealth(ObjectProvider<ServiceDiscovery> discovery) {
        this.discovery = discovery;
    }

    @Override
    public Mono<Health> health() {
        return Mono.fromSupplier(() -> {
            ServiceDiscovery client = discovery.getIfAvailable();
            return (client != null && client.isReady() ? Health.up() : Health.down()).build();
        });
    }
}
