package com.yt.data.parse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.net.ssl.SSLSocket;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "UPLOAD_CHAIN_TEST_URL", matches = ".+")
class UploadRetentionTest {
    private final String marker = "UPLOAD-CLEANUP-" + UUID.randomUUID() + "@example.test";
    private UploadChainTestSupport chain;

    @BeforeEach
    void opensTheRealIngress() throws Exception {
        chain = new UploadChainTestSupport();
    }

    @AfterEach
    void clearsTheTestScope() {
        if (chain != null) {
            chain.close();
        }
    }

    // Verifies: [AC-24] [INV-01].
    @Test
    @DisplayName("AC-24 正常 multipart 上传后暂存和日志不保留合成联系信息")
    void cleansUpAnAcceptedUpload() throws Exception {
        String sample = new String(Files.readAllBytes(Paths.get("..", "..", "tests", "fixtures", "imports", "valid.csv")),
                StandardCharsets.UTF_8).split("\\R", 3)[0] + "\n合成暂存企业,合成岗位,合成招聘公告甲,"
                + "2026-11-26T09:30:00+08:00,https://recruitment.example.test/upload,合成出处,,,,,,,\"技能：统计分析\n联系："
                + marker + "\",3,统计分析,,\n";
        assertThat(chain.upload("valid.csv", sample.getBytes(StandardCharsets.UTF_8)).json(201).required("status").textValue())
                .isEqualTo("READY");
        awaitEmptyTemporaries();
        chain.assertNoRetainedUpload(marker);
    }

    // Verifies: [AC-24] [INV-01].
    @Test
    @DisplayName("AC-24 Nginx 在读取超限请求体前返回 413，Servlet 文件超限后清空暂存")
    void rejectsOversizeAtIngressAndCleansUpAServletRejection() throws Exception {
        byte[] bytes = new byte[1024 * 1024 + 1];
        byte[] contact = marker.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(contact, 0, bytes, 0, contact.length);
        assertThat(chain.upload("over-limit.csv", bytes).json(413).required("code").textValue()).isEqualTo("PAYLOAD_TOO_LARGE");
        awaitEmptyTemporaries();
        chain.assertNoRetainedUpload(marker);
        assertThat(chain.data().queryForObject("SELECT COUNT(*) FROM import_batch WHERE scope_id=?", Integer.class, chain.scope())).isZero();

        try (SSLSocket socket = chain.startUpload(3 * 1024 * 1024, true);
             BufferedReader response = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII))) {
            assertThat(response.readLine()).startsWith("HTTP/1.1 413 ");
        }
    }

    // Verifies: [AC-24] [INV-01].
    @Test
    @DisplayName("AC-24 中断 multipart 上传只使用有配额内存卷并清理已写入的暂存文件")
    void cleansUpAfterTheClientDisconnects() throws Exception {
        try (SSLSocket socket = chain.startUpload(512 * 1024, false)) {
            OutputStream request = socket.getOutputStream();
            request.write(UploadChainTestSupport.partStart("interrupted.csv"));
            byte[] bytes = new byte[256 * 1024];
            Arrays.fill(bytes, (byte) 'x');
            byte[] contact = marker.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(contact, 0, bytes, 0, contact.length);
            request.write(bytes);
            request.flush();
            awaitServletFile();
            assertThat(chain.compose("exec", "-T", "data-service", "cat", "/proc/mounts")).containsPattern(
                    "(?m)^tmpfs /run/multipart tmpfs .*size=");
        }
        awaitEmptyTemporaries();
        chain.assertNoRetainedUpload(marker);
        assertThat(chain.data().queryForObject("SELECT COUNT(*) FROM import_batch WHERE scope_id=?", Integer.class, chain.scope())).isZero();
        assertThat(chain.compose("exec", "-T", "nginx", "cat", "/proc/mounts")).containsPattern(
                "(?m)^tmpfs /run/upload-body tmpfs .*size=");
    }

    private void awaitServletFile() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (!temporaryFiles().trim().isEmpty()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("未观察到 Servlet 正在写入中断上传的暂存文件");
    }

    private void awaitEmptyTemporaries() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (temporaryFiles().trim().isEmpty()) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(temporaryFiles()).as("上传结束后的暂存文件").isBlank();
    }

    private String temporaryFiles() throws Exception {
        return chain.compose("exec", "-T", "data-service", "find", "/run/multipart", "-type", "f");
    }
}
