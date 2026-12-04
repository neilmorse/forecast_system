package com.yt.gateway.config;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.listener.NamingEvent;
import com.alibaba.nacos.api.naming.pojo.Instance;
import org.springframework.boot.web.reactive.context.ReactiveWebServerInitializedEvent;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import javax.annotation.PreDestroy;
import java.io.StringReader;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Component
public final class ServiceDiscovery implements DiscoveryClient {
    private static final String CONFIG_DATA_ID = "forcast-system.properties";
    private static final List<String> BUSINESS_SERVICES =
            Collections.unmodifiableList(Arrays.asList("user-service", "data-service"));

    private final Environment environment;
    private final Map<String, List<Instance>> snapshots = new ConcurrentHashMap<>();
    private volatile NamingService naming;
    private String service;
    private String group;
    private Instance registration;

    public ServiceDiscovery(Environment environment) {
        this.environment = environment;
    }

    // Implements: [AC-02] [AC-25], [ARCH-08] registration and subscriptions for manual import.
    @EventListener
    public void start(ReactiveWebServerInitializedEvent event) throws Exception {
        service = environment.getRequiredProperty("spring.application.name");
        group = required("nacos.group");

        Properties connection = new Properties();
        connection.setProperty(PropertyKeyConst.SERVER_ADDR, required("nacos.server-addr"));
        connection.setProperty(PropertyKeyConst.USERNAME, required("nacos.username"));
        connection.setProperty(PropertyKeyConst.PASSWORD, required("nacos.password"));

        String cluster = loadCluster(connection);
        String ip = environment.getProperty("nacos.instance-ip");
        registration = new Instance();
        registration.setIp(StringUtils.hasText(ip) ? ip : InetAddress.getLocalHost().getHostAddress());
        registration.setPort(event.getWebServer().getPort());
        registration.setClusterName(cluster);

        naming = NacosFactory.createNamingService(connection);
        for (String businessService : BUSINESS_SERVICES) {
            naming.subscribe(businessService, group, value -> {
                if (value instanceof NamingEvent) {
                    List<Instance> available = ((NamingEvent) value).getInstances().stream()
                            .filter(instance -> instance.isHealthy() && instance.isEnabled() && instance.getWeight() > 0)
                            .collect(Collectors.toList());
                    snapshots.put(businessService, available);
                }
            });
        }
        naming.registerInstance(service, group, registration);
    }

    private String loadCluster(Properties connection) throws Exception {
        ConfigService config = NacosFactory.createConfigService(connection);
        try (AutoCloseable shutdown = config::shutDown) {
            String content = config.getConfig(CONFIG_DATA_ID, group, 5000);
            Assert.state("UP".equals(config.getServerStatus()), "Nacos configuration unavailable for group " + group);
            String requiredConfig = "Required Nacos configuration " + CONFIG_DATA_ID + " in group " + group;
            Assert.state(StringUtils.hasText(content), requiredConfig + " is missing");
            Properties settings = new Properties();
            settings.load(new StringReader(content));
            String cluster = settings.getProperty("cluster-name");
            Assert.state(StringUtils.hasText(cluster), requiredConfig + " must contain cluster-name");
            return cluster.trim();
        }
    }

    private String required(String key) {
        String value = environment.getProperty(key);
        Assert.state(StringUtils.hasText(value), "Required configuration " + key + " is missing");
        return value;
    }

    @Override
    public String description() {
        return "Nacos business service subscription";
    }

    @Override
    public List<ServiceInstance> getInstances(String serviceId) {
        return snapshots.getOrDefault(serviceId, Collections.emptyList()).stream()
                .map(instance -> new DefaultServiceInstance(
                        instance.getInstanceId(), serviceId, instance.getIp(), instance.getPort(), false))
                .collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    @Override
    public List<String> getServices() {
        return BUSINESS_SERVICES;
    }

    // Implements: [AC-02] [AC-25] [ARCH-08] [ARCH-09].
    boolean isReady() {
        return naming != null && "UP".equals(naming.getServerStatus())
                && BUSINESS_SERVICES.stream().allMatch(serviceId -> !getInstances(serviceId).isEmpty());
    }

    @PreDestroy
    public void stop() throws Exception {
        if (naming != null) {
            try (AutoCloseable shutdown = naming::shutDown) {
                naming.deregisterInstance(service, group, registration);
            }
        }
    }
}
