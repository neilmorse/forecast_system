package com.yt.data.parse;

import com.yt.data.DataApplication;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.ImportPreviewService;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static com.yt.data.mapper.ImportLockTestSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = DataApplication.class, properties = {
        "spring.servlet.multipart.max-file-size=16KB", "import.upload.max-expanded-size=24KB",
        "import.upload.max-data-rows=2", "import.upload.max-concurrent-parses=1"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
class UploadLimitsTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate data;
    @Autowired ImportPreviewService previews;
    @MockBean AuthorizationClient authorization;
    @MockBean JwtDecoder jwtDecoder;

    private long scope;

    @BeforeEach
    void createsScope() {
        scope = ThreadLocalRandom.current().nextLong(10_000, Long.MAX_VALUE);
        data.update("INSERT INTO scope_control (scope_id) VALUES (?)", scope);
        data.update("INSERT INTO scope_source_policy SELECT ?, source_id, can_acquire, retain_fields, display_fields "
                + "FROM scope_source_policy WHERE scope_id=101 AND source_id=201", scope);
    }

    @AfterEach
    void removesScope() {
        for (String table : new String[]{"import_column_mapping", "import_field_change", "import_row", "import_batch", "scope_source_policy", "scope_control"}) {
            data.update("DELETE FROM " + table + " WHERE scope_id=?", scope);
        }
    }

    // Verifies: [AC-18] [AC-24] [INV-07].
    @Test
    @DisplayName("AC-18/24 上传超过合成字节上限时返回 413 且不保存批次")
    void rejectsOversizedUploads() throws Exception {
        assertLimited(file("large.csv", new byte[16 * 1024 + 1]));
    }

    // Verifies: [AC-18] [AC-24] [INV-07].
    @ParameterizedTest(name = "AC-18/24 {0} 超过逻辑行数上限时返回 413")
    @ValueSource(strings = {"csv", "xlsx"})
    void rejectsExcessDataRows(String format) throws Exception {
        byte[] input;
        if ("csv".equals(format)) {
            String csv = new String(valid("csv"), StandardCharsets.UTF_8).trim();
            input = (csv + "\n" + csv.split("\\R", 3)[1] + "\n").getBytes(StandardCharsets.UTF_8);
        } else {
            try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(valid("xlsx")), false);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                Row last = workbook.getSheetAt(0).getRow(2);
                Row added = workbook.getSheetAt(0).createRow(3);
                for (Cell cell : last) {
                    added.createCell(cell.getColumnIndex()).setCellValue(cell.toString());
                }
                workbook.write(out);
                input = out.toByteArray();
            }
        }
        assertLimited(file("rows." + format, input));
    }

    // Verifies: [AC-18] [AC-24] [INV-07].
    @Test
    @DisplayName("AC-18/24 Excel 上传字节合规但解压总量超限时返回 413")
    void rejectsOversizedExpandedWorkbook() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(valid("xlsx")));
             ZipOutputStream output = new ZipOutputStream(bytes)) {
            for (ZipEntry entry; (entry = input.getNextEntry()) != null;) {
                output.putNextEntry(new ZipEntry(entry.getName()));
                byte[] buffer = new byte[1024];
                for (int read; (read = input.read(buffer)) != -1;) {
                    output.write(buffer, 0, read);
                }
                if (entry.getName().equals("xl/worksheets/sheet1.xml")) {
                    for (int i = 0; i < 24 * 1024; i++) {
                        output.write(' ');
                    }
                }
                output.closeEntry();
            }
        }
        assertThat(bytes.size()).isLessThan(16 * 1024);
        assertLimited(file("expanded.xlsx", bytes.toByteArray()));
    }

    // Verifies: [AC-18] [AC-24] [INV-07].
    @Test
    @DisplayName("AC-18/24 并发解析超限时拒绝后到的上传，释放后可以再次上传")
    void limitsConcurrentParsingAndReleasesTheSlot() throws Exception {
        byte[] csv = valid("csv");
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        InputStream gated = new ByteArrayInputStream(csv) {
            @Override
            public synchronized int read(byte[] buffer, int offset, int length) {
                reading.countDown();
                try {
                    await(release);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("等待读取同步点时中断", interrupted);
                }
                return super.read(buffer, offset, length);
            }
        };
        Jwt session = Jwt.withTokenValue("synthetic-upload").header("alg", "RS256").subject("10101").build();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> first = executor.submit(() -> previews.upload(session, scope, "first.csv", gated));
            await(reading);
            assertLimited(file("second.csv", csv));
            release.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isNotNull();
            upload(file("second.csv", csv)).andExpect(status().isCreated());
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    // Verifies: [AC-18] [AC-24] [INV-07].
    @ParameterizedTest(name = "AC-18/24 合规的 {0} 文件建立待确认映射批次")
    @ValueSource(strings = {"csv", "xlsx"})
    void acceptsValidFilesWithinTheCaps(String format) throws Exception {
        upload(file("valid." + format, valid(format))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("MAPPING_REQUIRED"));
        assertThat(count("recruitment_publication")).isZero();
    }

    // Verifies: [AC-18] [INV-07].
    @ParameterizedTest(name = "AC-18 {0} 格式内容错误返回可查阅的 422")
    @ValueSource(strings = {"csv", "xlsx"})
    void rejectsMalformedContentWithDiagnostics(String format) throws Exception {
        byte[] bytes = "csv".equals(format)
                ? (new String(valid("csv"), StandardCharsets.UTF_8).split("\\R", 2)[0] + "\n\"未闭合")
                        .getBytes(StandardCharsets.UTF_8)
                : "不是工作簿".getBytes(StandardCharsets.UTF_8);
        assertMalformed(file("invalid." + format, bytes));
    }

    // Verifies: [AC-18] [INV-07].
    @Test
    @DisplayName("AC-18 非 UTF-8 的 CSV 内容返回 422")
    void rejectsInvalidUtf8() throws Exception {
        byte[] header = (new String(valid("csv"), StandardCharsets.UTF_8).split("\\R", 2)[0] + "\n")
                .getBytes(StandardCharsets.UTF_8);
        byte[] invalid = Arrays.copyOf(header, header.length + 1);
        invalid[header.length] = (byte) 0xff;
        assertMalformed(file("invalid-encoding.csv", invalid));
    }

    // Verifies: [AC-18] [INV-07].
    @Test
    @DisplayName("AC-18 压缩内容被截断的 Excel 返回 422")
    void rejectsATruncatedWorkbook() throws Exception {
        assertMalformed(file("truncated.xlsx", Arrays.copyOf(valid("xlsx"), 100)));
    }

    // Verifies: [AC-18] [AC-24] [INV-07].
    @Test
    @DisplayName("AC-18/24 读取故障返回带请求标识的 500 且不保存批次")
    void reportsUnexpectedReadFailureWithoutDisclosingItsContent() throws Exception {
        upload(new MockMultipartFile("file", "broken.csv", "text/csv", new byte[]{1}) {
            @Override
            public InputStream getInputStream() {
                return new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("合成读取故障");
                    }
                };
            }
        }).andExpect(status().isInternalServerError()).andExpect(jsonPath("$.requestId").isString())
                .andExpect(jsonPath("$.batchId").doesNotExist()).andExpect(jsonPath("$.issues").isEmpty());
        assertThat(count("import_batch")).isZero();
        assertThat(count("recruitment_publication")).isZero();
    }

    @Test
    @DisplayName("AC-18 ZIP 完整但缺少工作簿部件时返回可查阅的 422")
    void rejectsAnIncompleteWorkbookPackage() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("notes.txt"));
            zip.write("notes".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        assertMalformed(file("incomplete.xlsx", bytes.toByteArray()));
    }

    private void assertLimited(MockMultipartFile file) throws Exception {
        upload(file).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"))
                .andExpect(jsonPath("$.batchId").doesNotExist());
        assertThat(count("import_batch")).isZero();
        assertThat(count("recruitment_publication")).isZero();
    }

    private void assertMalformed(MockMultipartFile file) throws Exception {
        upload(file).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.batchId").isString()).andExpect(jsonPath("$.issues[0].code").value("INVALID_FIELD"));
        assertThat(count("recruitment_publication")).isZero();
    }

    private ResultActions upload(MockMultipartFile file) throws Exception {
        return mvc.perform(multipart("/api/scopes/" + scope + "/import-batches").file(file)
                .with(jwt().jwt(token -> token.subject("10101"))));
    }

    private int count(String table) {
        return data.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE scope_id=?", Integer.class, scope);
    }

    private static MockMultipartFile file(String name, byte[] bytes) {
        return new MockMultipartFile("file", name, "application/octet-stream", bytes);
    }

    private static byte[] valid(String format) throws IOException {
        return Files.readAllBytes(Paths.get("..", "..", "tests", "fixtures", "imports", "valid." + format));
    }
}
