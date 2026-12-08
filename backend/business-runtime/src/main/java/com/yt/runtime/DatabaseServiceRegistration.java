package com.yt.runtime;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.web.servlet.context.ServletWebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;

import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import javax.annotation.PreDestroy;
import javax.sql.DataSource;
import java.io.StringReader;
import java.net.InetAddress;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

public class DatabaseServiceRegistration implements HealthIndicator {
    private static final String CONFIG_DATA_ID = "forcast-system.properties";
    private final String database;

    private final Environment environment;
    private final DataSource dataSource;
    private volatile NamingService naming;
    private String service;
    private String group;
    private Instance registration;

    public DatabaseServiceRegistration(Environment environment, DataSource dataSource, String database) {
        this.database = database;
        this.environment = environment;
        this.dataSource = dataSource;
    }

    // Implements: [AC-02] [AC-25], [ARCH-08] validate the owned database before registration.
    @EventListener
    public void start(ServletWebServerInitializedEvent event) throws Exception {
        if ("management".equals(event.getApplicationContext().getServerNamespace())) return;
        required("spring.datasource.password");
        verifyDatabase();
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
        naming.registerInstance(service, group, registration);
    }

    private void verifyDatabase() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            String actual = connection.getCatalog();
            Assert.state(database.equals(actual), "Expected database " + database + " but connected to " + actual);
        }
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

    // Implements: [AC-02] [AC-25] [ARCH-08] [ARCH-09].
    @Override
    public Health health() {
        return (naming != null && "UP".equals(naming.getServerStatus()) ? Health.up() : Health.down()).build();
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
