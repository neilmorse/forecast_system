package com.yt.gateway.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.util.StreamUtils.copyToString;

@EnabledIfEnvironmentVariable(named = "SERVICE_HEALTH_TEST_PROJECT", matches = ".+")
class ServiceHealthTest {
    private static final String HEALTH = "/actuator/health";
    private static final String LIVENESS = HEALTH + "/liveness";
    private static final String READINESS = HEALTH + "/readiness";

    // Verifies: [AC-02] [AC-25] [ARCH-08] [ARCH-09].
    @ParameterizedTest(name = "AC-02/25 {0} 的内网存活与就绪探针均可用")
    @ValueSource(strings = {"gateway-service", "user-service", "data-service"})
    void exposesInternalLivenessAndReadiness(String service) throws Exception {
        assertStatus(service, LIVENESS, "200");
        assertStatus(service, READINESS, "200");
    }

    // Verifies: [AC-02] [AC-25] [ARCH-08] [ARCH-09].
    @ParameterizedTest(name = "AC-02/25 断开并恢复 {0} 时 {1} 的存活与就绪可独立判断")
    @CsvSource({
        "redis, gateway-service",
        "mysql, user-service data-service",
        "nacos, gateway-service user-service data-service",
        "user-service, data-service gateway-service",
        "data-service, gateway-service"
    })
    void readinessFailsAndRecoversWhileProcessRemainsLive(String dependency, String affected) throws Exception {
        String[] services = affected.split(" ");
        for (String service : services) {
            awaitReadiness(service, "200");
        }
        try {
            compose("stop", "--timeout", "3", dependency);
            for (String service : services) {
                awaitReadiness(service, "503");
                assertStatus(service, LIVENESS, "200");
            }
            assertNotPublic(READINESS);
        } finally {
            compose("start", dependency);
            for (String service : services) {
                awaitReadiness(service, "200");
                assertStatus(service, LIVENESS, "200");
            }
        }
    }

    // Verifies: [AC-25] [ARCH-08] [ARCH-09].
    @Test
    @DisplayName("AC-25 公网入口拒绝访问健康、存活与就绪端点")
    void healthEndpointsAreNotPublic() throws Exception {
        for (String path : Arrays.asList(HEALTH, LIVENESS, READINESS)) {
            assertNotPublic(path);
        }
    }

    private static void awaitReadiness(String service, String expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        String actual;
        do {
            actual = probe("http://" + service + ":8080" + READINESS);
            if (expected.equals(actual)) {
                return;
            }
            if (!"200".equals(actual) && !"503".equals(actual)) {
                break;
            }
            Thread.sleep(500);
        } while (System.nanoTime() < deadline);
        assertThat(actual).as("%s%s", service, READINESS).isEqualTo(expected);
    }

    private static void assertStatus(String service, String path, String expected) throws Exception {
        assertThat(probe("http://" + service + ":8080" + path)).as("%s%s", service, path).isEqualTo(expected);
    }

    private static void assertNotPublic(String path) throws Exception {
        assertThat(probe("https://127.0.0.1" + path, "--cacert", "/run/secrets/nginx-certificate"))
                .as("公网入口 %s", path).isEqualTo("404");
    }

    private static String probe(String url, String... options) throws Exception {
        List<String> arguments = new ArrayList<>(Arrays.asList("exec", "-T", "nginx", "curl",
                "--silent", "--max-time", "38", "--output", "/dev/null", "--write-out", "%{http_code}"));
        arguments.addAll(Arrays.asList(options));
        arguments.add(url);
        return compose(arguments.toArray(new String[0]));
    }

    private static String compose(String... arguments) throws Exception {
        List<String> command = new ArrayList<>(Arrays.asList("docker", "compose", "--project-name",
                System.getenv("SERVICE_HEALTH_TEST_PROJECT"), "--env-file", System.getenv("UPLOAD_CHAIN_TEST_COMPOSE_ENV"),
                "-f", "deploy/compose.yaml"));
        String override = System.getenv("UPLOAD_CHAIN_TEST_COMPOSE_OVERRIDE");
        if (override != null && !override.isEmpty()) {
            command.addAll(Arrays.asList("-f", override));
        }
        command.addAll(Arrays.asList(arguments));
        Process process = new ProcessBuilder(command).directory(Paths.get("..", "..").toFile()).redirectErrorStream(true).start();
        try (InputStream output = process.getInputStream()) {
            assertThat(process.waitFor(45, TimeUnit.SECONDS)).as("Compose %s", arguments[0]).isTrue();
            String result = copyToString(output, StandardCharsets.UTF_8).trim();
            assertThat(process.exitValue()).as("Compose %s output: %s", arguments[0], result).isZero();
            return result;
        } finally {
            process.destroyForcibly();
        }
    }
}
