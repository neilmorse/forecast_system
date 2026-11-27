package com.yt.gateway.config;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.listener.EventListener;
import com.alibaba.nacos.api.naming.listener.NamingEvent;
import com.alibaba.nacos.api.naming.pojo.Instance;
import com.yt.gateway.GatewayApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.reactive.context.ReactiveWebServerApplicationContext;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

@EnabledIfEnvironmentVariable(named = "NACOS_TEST_SERVER_ADDR", matches = ".+")
class ServiceDiscoveryTest {
    private static final String GROUP = "forcast-test-" + UUID.randomUUID();
    private static final String DATA_ID = "forcast-system.properties";
    private static final String CLUSTER = "synthetic";
    private static final String HOST = "127.0.0.1";
    private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(25);
    private static final Duration DISCOVERY_TIMEOUT = Duration.ofSeconds(8);
    private static final Pattern TOMCAT_PORT = Pattern.compile("Tomcat started on port\\(s\\): (\\d+)");
    private static ConfigService config;
    private static NamingService naming;

    @BeforeAll
    static void checkNacosAndPublishNonSensitiveConfiguration() throws Exception {
        Properties properties = new Properties();
        properties.setProperty(PropertyKeyConst.SERVER_ADDR, requiredEnv("NACOS_TEST_SERVER_ADDR"));
        properties.setProperty(PropertyKeyConst.USERNAME, requiredEnv("NACOS_USERNAME"));
        properties.setProperty(PropertyKeyConst.PASSWORD, requiredEnv("NACOS_PASSWORD"));
        config = NacosFactory.createConfigService(properties);
        naming = NacosFactory.createNamingService(properties);
        String content = "cluster-name=" + CLUSTER;
        assertThat(config.publishConfig(DATA_ID, GROUP, content, "properties")).as("Nacos real config publish").isTrue();
        eventually(DISCOVERY_TIMEOUT, () -> assertThat(config.getConfig(DATA_ID, GROUP, 5000))
                .as("published configuration is available from real Nacos").isEqualTo(content));
        assertThat(config.getConfig(DATA_ID, GROUP + "-missing", 5000)).isNull();

        int probePort = 18090;
        CountDownLatch event = new CountDownLatch(1);
        EventListener listener = value -> {
            if (value instanceof NamingEvent && ((NamingEvent) value).getInstances().stream()
                    .anyMatch(instance -> instance.getPort() == probePort)) {
                event.countDown();
            }
        };
        naming.subscribe("dependency-probe", GROUP, listener);
        try {
            naming.registerInstance("dependency-probe", GROUP, HOST, probePort, CLUSTER);
            assertThat(event.await(8, TimeUnit.SECONDS)).as("Nacos real registration and subscription preflight").isTrue();
            System.out.println("Nacos preflight passed: configuration publish/read and registration/subscription event");
        } finally {
            naming.deregisterInstance("dependency-probe", GROUP, HOST, probePort, CLUSTER);
            naming.unsubscribe("dependency-probe", GROUP, listener);
        }
    }

    @AfterAll
    static void closeNacosClients() throws Exception {
        try {
            if (config != null) {
                try {
                    assertThat(config.removeConfig(DATA_ID, GROUP)).as("remove synthetic Nacos configuration").isTrue();
                } finally {
                    config.shutDown();
                }
            }
        } finally {
            if (naming != null) {
                naming.shutDown();
            }
        }
    }

    // Implements: [AC-02] [AC-25], [ARCH-08] registration for the manual import services.
    @Test
    @DisplayName("AC-02 / AC-25 三个服务使用 Nacos 非敏感配置注册实际监听端口")
    void registersGatewayUserAndDataServices() throws Exception {
        try (ReactiveWebServerApplicationContext gateway = startGateway(GROUP);
             BusinessService user = launch("user-service", "user", "user", true);
             BusinessService data = launch("data-service", "data", "data", true)) {
            List<String> expected = Arrays.asList(
                    "gateway-service:" + gateway.getWebServer().getPort() + ":" + CLUSTER,
                    "user-service:" + user.startedPort("UserApplication") + ":" + CLUSTER,
                    "data-service:" + data.startedPort("DataApplication") + ":" + CLUSTER);
            eventually(DISCOVERY_TIMEOUT, () -> {
                List<String> actual = new ArrayList<>();
                for (String service : Arrays.asList("gateway-service", "user-service", "data-service")) {
                    for (Instance instance : naming.getAllInstances(service, GROUP, false)) {
                        assertThat(instance.getIp()).isEqualTo(HOST);
                        actual.add(service + ":" + instance.getPort() + ":" + instance.getClusterName());
                    }
                }
                assertThat(actual).as("实际 Nacos 注册的服务、监听端口和集群").containsExactlyInAnyOrderElementsOf(expected);
            });
        }
        eventually(DISCOVERY_TIMEOUT, () -> {
            for (String service : Arrays.asList("gateway-service", "user-service", "data-service")) {
                assertThat(naming.getAllInstances(service, GROUP, false)).as("%s unregisters on shutdown", service).isEmpty();
            }
        });
    }

    // Implements: [AC-02] [AC-25], [ARCH-08] gateway subscription to the business services.
    @Test
    @DisplayName("AC-02 / AC-25 网关订阅快照反映业务服务实例加入及移除")
    void gatewaySnapshotTracksInstanceRegistrationAndRemoval() throws Exception {
        int port = 18091;
        try (ReactiveWebServerApplicationContext gateway = startGateway(GROUP)) {
            DiscoveryClient discovery = gateway.getBean(DiscoveryClient.class);
            assertThat(discovery.getInstances("user-service")).isEmpty();
            naming.registerInstance("user-service", GROUP, HOST, port, CLUSTER);
            try {
                eventually(DISCOVERY_TIMEOUT, () -> assertThat(discovery.getInstances("user-service"))
                        .as("网关订阅快照的新增实例端口").extracting(ServiceInstance::getPort).contains(port));
            } finally {
                naming.deregisterInstance("user-service", GROUP, HOST, port, CLUSTER);
            }
            eventually(DISCOVERY_TIMEOUT, () -> assertThat(discovery.getInstances("user-service"))
                    .as("网关订阅快照移除已注销的实例").extracting(ServiceInstance::getPort).doesNotContain(port));
        }
    }

    // Implements: [AC-25], [ARCH-08] missing Nacos environment configuration fails startup.
    @Test
    @DisplayName("AC-25 缺失环境的 Nacos 配置时，网关显式拒绝启动")
    void gatewayFailsStartupWhenNacosConfigurationIsMissing() {
        RuntimeException failure = assertThrows(RuntimeException.class, () -> {
            try (ReactiveWebServerApplicationContext ignored = startGateway(GROUP + "-missing")) {
                // Startup itself must fail.
            }
        }, "缺失 Nacos 配置时网关必须启动失败");
        assertThat(failure).hasStackTraceContaining("Required Nacos configuration forcast-system.properties")
                .hasStackTraceContaining(GROUP + "-missing");
    }

    // Implements: [AC-25], [ARCH-08] required database configuration fails startup.
    @ParameterizedTest(name = "AC-25 {0} 缺少 DB_PASSWORD 时显式拒绝启动")
    @CsvSource({"user-service,user", "data-service,data"})
    void businessServiceFailsStartupWithoutDatabasePassword(String service, String database) throws Exception {
        try (BusinessService process = launch(service, database, database, false)) {
            process.assertStartupFailure("DB_PASSWORD");
            assertThat(naming.getAllInstances(service, GROUP, false)).isEmpty();
        }
    }

    // Implements: [AC-25], [ARCH-08] connected database must belong to the business service.
    @ParameterizedTest(name = "AC-25 {0} 连到其他业务库时显式拒绝启动")
    @CsvSource({"user-service,user,data", "data-service,data,user"})
    void businessServiceFailsStartupWithWrongDatabase(String service, String expected, String actual) throws Exception {
        try (BusinessService process = launch(service, expected, actual, true)) {
            process.assertStartupFailure("Expected database " + expected + "_db but connected to " + actual + "_db");
            assertThat(naming.getAllInstances(service, GROUP, false)).isEmpty();
        }
    }

    private static ReactiveWebServerApplicationContext startGateway(String group) {
        return (ReactiveWebServerApplicationContext) new SpringApplicationBuilder(GatewayApplication.class)
                .registerShutdownHook(false)
                .run("--server.port=0", "--nacos.server-addr=" + requiredEnv("NACOS_TEST_SERVER_ADDR"),
                        "--nacos.group=" + group, "--nacos.instance-ip=" + HOST);
    }

    private static BusinessService launch(String service, String expectedDatabase, String database, boolean hasPassword)
            throws IOException {
        Path jar = Paths.get("..", service, "target", service + ".jar").toAbsolutePath().normalize();
        assertThat(jar).as("Package user-service and data-service before the Nacos integration test").isRegularFile();
        Path java = Paths.get(System.getProperty("java.home"), "bin", "java");
        Path log = Files.createTempFile(service + "-nacos-", ".log");
        ProcessBuilder builder = new ProcessBuilder(java.toString(), "-jar", jar.toString(), "--server.port=0",
                "--spring.datasource.url=jdbc:mysql://" + HOST + ":" + requiredEnv("NACOS_TEST_DB_PORT") + "/" + database + "_db",
                "--spring.datasource.username=" + database + "_service");
        Map<String, String> environment = builder.environment();
        environment.put("NACOS_SERVER_ADDR", requiredEnv("NACOS_TEST_SERVER_ADDR"));
        environment.put("NACOS_GROUP", GROUP);
        environment.put("NACOS_INSTANCE_IP", HOST);
        if (hasPassword) {
            environment.put("DB_PASSWORD", requiredEnv(database.equals("user") ? "USER_DB_PASSWORD" : "DATA_DB_PASSWORD"));
        } else {
            environment.remove("DB_PASSWORD");
        }
        builder.redirectErrorStream(true).redirectOutput(log.toFile());
        return new BusinessService(builder.start(), log, service + " -> " + expectedDatabase + "_db");
    }

    private static String requiredEnv(String key) {
        String value = System.getenv(key);
        assertThat(value).as("required integration environment %s", key).isNotBlank();
        return value;
    }

    private static void eventually(Duration timeout, CheckedAssertion assertion) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            try {
                assertion.check();
                return;
            } catch (AssertionError failure) {
                if (System.nanoTime() >= deadline) {
                    throw failure;
                }
                Thread.sleep(100);
            }
        }
    }

    private interface CheckedAssertion {
        void check() throws Exception;
    }

    private static final class BusinessService implements AutoCloseable {
        private final Process process;
        private final Path log;
        private final String description;

        private BusinessService(Process process, Path log, String description) {
            this.process = process;
            this.log = log;
            this.description = description;
        }

        private int startedPort(String application) throws Exception {
            eventually(STARTUP_TIMEOUT, () -> {
                if (!process.isAlive()) {
                    throw new IllegalStateException(description + " exited before startup:\n" + output());
                }
                assertThat(output()).as(description).contains("Started " + application);
            });
            Matcher matcher = TOMCAT_PORT.matcher(output());
            assertThat(matcher.find()).as("%s actual Tomcat port", description).isTrue();
            return Integer.parseInt(matcher.group(1));
        }

        private void assertStartupFailure(String message) throws Exception {
            long deadline = System.nanoTime() + STARTUP_TIMEOUT.toNanos();
            while (process.isAlive() && System.nanoTime() < deadline) {
                if (output().contains("JVM running for")) {
                    fail(description + " should reject startup for " + message + " but started successfully");
                }
                process.waitFor(100, TimeUnit.MILLISECONDS);
            }
            assertThat(process.isAlive()).as("%s should exit after failed startup", description).isFalse();
            assertThat(process.exitValue()).as(description).isNotZero();
            assertThat(output()).as(description).contains(message);
        }

        private String output() throws IOException {
            return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        }

        @Override
        public void close() throws Exception {
            process.destroy();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                assertThat(process.waitFor(5, TimeUnit.SECONDS)).as(description).isTrue();
            }
            Files.delete(log);
        }
    }
}
