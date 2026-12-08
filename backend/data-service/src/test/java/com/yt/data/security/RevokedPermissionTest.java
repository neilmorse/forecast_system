package com.yt.data.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.yt.data.DataApplication;
import com.yt.data.mapper.ImportDatabaseSnapshot;
import com.yt.data.parse.ImportCaseFiles;
import com.yt.data.parse.ImportCaseFiles.Format;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestTemplate;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static com.yt.data.parse.UploadChainTestSupport.selections;
import static com.yt.data.mapper.ImportLockTestSupport.await;
import static com.yt.data.mapper.ImportLockTestSupport.awaitRowLockWait;
import static com.yt.data.security.AuthorizationClient.Action.PREVIEW;
import static com.yt.data.security.AuthorizationClient.Action.SUBMIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = DataApplication.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "USER_DB_TEST_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "REVOCATION_TEST_USER_URL", matches = ".+")
class RevokedPermissionTest {
    private static final String PASSWORD = "synthetic-test-password";
    private static final String PASSWORD_HASH = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(PASSWORD);
    private static final String PAGE = "?page=1&size=20";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate data;
    @Autowired PlatformTransactionManager transactions;
    @SpyBean AuthorizationClient authorization;

    private final List<Long> accounts = new ArrayList<>();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private JdbcTemplate users;
    private long scope;
    private String actor;
    private String observer;
    private ObjectNode files;

    private enum Revocation {
        ACCOUNT(401), ROLE(403), SCOPE(403);

        final int status;

        Revocation(int status) {
            this.status = status;
        }
    }

    private enum TransportFault { DISCONNECT, TIMEOUT }

    @BeforeEach
    void opensTwoSessionsInAnIndependentScope() throws Exception {
        assertThat(data.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("data_db");
        assertThat(data.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        users = ImportDatabaseSnapshot.userDatabase();
        scope = ThreadLocalRandom.current().nextLong(10_000, Long.MAX_VALUE);
        data.update("INSERT INTO scope_control (scope_id) VALUES (?)", scope);
        assertThat(data.update("INSERT INTO scope_source_policy (scope_id, source_id, can_acquire, retain_fields, display_fields) "
                + "SELECT ?, source_id, can_acquire, JSON_ARRAY_APPEND(retain_fields,'$','confirmationBasis'), "
                + "JSON_ARRAY_APPEND(display_fields,'$','confirmationBasis') FROM scope_source_policy WHERE scope_id=101 AND source_id=201",
                scope)).isEqualTo(1);
        users.update("INSERT INTO auth_scope (id, label) VALUES (?, '合成实时权限范围')", scope);
        actor = login("actor");
        observer = login("observer");
        assertThat(actor).isNotEqualTo(observer);
        files = (ObjectNode) ImportCaseFiles.load();
    }

    @AfterEach
    void removesOnlyThisScenariosData() throws InterruptedException {
        executor.shutdownNow();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        if (scope == 0) {
            return;
        }
        for (String table : Arrays.asList("successful_import", "import_column_mapping", "import_field_change", "publication_field_source",
                "publication_identifier", "publication_source", "import_row", "import_batch",
                "recruitment_publication", "scope_source_policy", "scope_control")) {
            data.update("DELETE FROM " + table + " WHERE scope_id=?", scope);
        }
        users.update("DELETE FROM scope_grant WHERE scope_id=?", scope);
        for (long account : accounts) {
            users.update("DELETE FROM user_role WHERE user_id=?", account);
            users.update("DELETE FROM user_account WHERE id=?", account);
        }
        users.update("DELETE FROM auth_scope WHERE id=?", scope);
    }

    // Verifies: [REQ-01] [AC-25] [INV-01].
    @ParameterizedTest(name = "AC-25 在锁内最终校验前撤销 {0}，禁止提交及后续访问")
    @EnumSource(Revocation.class)
    void deniesRevocationBeforeAdmissionAndProtectsTheScope(Revocation revocation) throws Exception {
        JsonNode ready = prepareConfirmedUpdate();
        String batch = ready.required("id").textValue();
        String publication = publicationId();
        Map<String, List<Map<String, Object>>> before = snapshot();
        CountDownLatch atCheck = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        pauseFinalCheck(atCheck, resume, false);

        Future<JsonNode> pending = executor.submit(() -> send(actor, submit(ready), revocation.status));
        try {
            await(atCheck);
            revoke(revocation);
        } finally {
            resume.countDown();
        }
        assertDenied(pending.get(10, TimeUnit.SECONDS), revocation.status);
        ObjectNode selection = selections(send(observer, get(batches() + "/" + batch + "/mapping"), 200));
        for (MockHttpServletRequestBuilder request : Arrays.asList(upload("first"), confirm(batch, "2"),
                get(batches() + "/" + batch + "/mapping"), mappingWrite(batch, selection),
                reupload("headcountChange", batch, ready.required("revision").textValue()),
                get(batches() + PAGE), get(batches() + "/" + batch), get(batches() + "/" + batch + "/rows" + PAGE),
                get(publications() + PAGE), get(publications() + "/" + publication))) {
            assertDenied(send(actor, request, revocation.status), revocation.status);
        }
        assertThat(send(observer, get(batches() + PAGE), 200).required("total").intValue()).isEqualTo(2);
        assertThat(send(observer, get(publications() + PAGE), 200).required("total").intValue()).isEqualTo(1);
        assertHeadcount("3");
        assertUnchanged(before);
    }

    // Verifies: [REQ-01] [AC-25] [INV-01].
    @Test
    @DisplayName("AC-25 上传已获准，但锁内预览校验前撤权会阻断预览")
    void checksAuthorizationAgainAtPreview() throws Exception {
        JsonNode working = send(actor, upload("first"), 201);
        String id = working.required("id").textValue();
        String mapping = batches() + "/" + id + "/mapping";
        assertDenied(send(observer, get(mapping), 404), 404);
        JsonNode saved = send(actor, mappingWrite(id, selections(send(actor, get(mapping), 200))), 200);
        Map<String, List<Map<String, Object>>> before = snapshot();
        doAnswer(call -> call.callRealMethod()).doAnswer(call -> {
            revoke(Revocation.SCOPE);
            return call.callRealMethod();
        }).when(authorization).check(any(), eq(Long.toString(scope)), eq(PREVIEW));

        assertDenied(send(actor, reupload("first", id, saved.required("revision").textValue()), 403), 403);
        assertThat(send(observer, get(batches() + PAGE), 200).required("total").intValue()).isZero();
        assertUnchanged(before);
    }

    // Verifies: [REQ-01] [AC-25] [INV-07]. Plan B2 defines this synthetic admission window.
    @Test
    @DisplayName("AC-25 最终校验通过后撤权，已准入事务可提交，后续请求被拒绝")
    void allowsAnAlreadyAdmittedTransactionToFinish() throws Exception {
        JsonNode ready = prepareConfirmedUpdate();
        CountDownLatch admitted = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        pauseFinalCheck(admitted, resume, true);
        Future<JsonNode> pending = executor.submit(() -> send(actor, submit(ready), 200));
        try {
            await(admitted);
            revoke(Revocation.ROLE);
        } finally {
            resume.countDown();
        }

        assertThat(pending.get(10, TimeUnit.SECONDS).required("status").textValue()).isEqualTo("COMMITTED");
        assertDenied(send(actor, get(batches() + PAGE), 403), 403);
        assertDenied(send(actor, submit(ready), 403), 403);
        assertHeadcount("5");
    }

    // Verifies: [AC-24] [AC-25] [INV-01] [INV-07].
    @Test
    @DisplayName("AC-24/25 来源用途撤销先获得范围锁时阻断提交及后续受限访问")
    void ordersSourceRevocationBeforeSubmission() throws Exception {
        JsonNode ready = prepareConfirmedUpdate();
        String publication = publicationId();
        String batch = ready.required("id").textValue();
        Map<String, List<Map<String, Object>>> before = snapshot();
        CountDownLatch revoked = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        Future<?> revoke = executor.submit(() -> changeSource("can_acquire=0", revoked, resume));
        Future<JsonNode> pending;
        try {
            await(revoked);
            pending = executor.submit(() -> send(actor, submit(ready), 403));
            awaitRowLockWait(data);
        } finally {
            resume.countDown();
        }
        revoke.get(10, TimeUnit.SECONDS);
        assertDenied(pending.get(10, TimeUnit.SECONDS), 403);
        assertDenied(send(actor, upload("first"), 403), 403);
        assertHeadcount("3");
        assertThat(send(observer, get(batches() + PAGE), 200).required("total").intValue()).isEqualTo(2);
        assertThat(send(observer, get(publications() + PAGE), 200).required("total").intValue()).isEqualTo(1);

        changeSource("display_fields=JSON_ARRAY()", new CountDownLatch(0), new CountDownLatch(0));
        assertThat(send(observer, get(batches() + PAGE), 200).required("total").intValue()).isZero();
        assertThat(send(observer, get(publications() + PAGE), 200).required("total").intValue()).isZero();
        for (MockHttpServletRequestBuilder request : Arrays.asList(get(batches() + "/" + batch),
                get(batches() + "/" + batch + "/rows" + PAGE), get(publications() + "/" + publication), confirm(batch, "2"))) {
            assertDenied(send(observer, request, 404), 404);
        }
        assertUnchanged(before);
    }

    // Verifies: [AC-25] [INV-01] [INV-07].
    @Test
    @DisplayName("AC-25 提交先获取范围锁时生效，来源用途撤销阻断后续写入")
    void ordersSubmissionBeforeSourceRevocation() throws Exception {
        JsonNode ready = prepareConfirmedUpdate();
        CountDownLatch admitted = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        pauseFinalCheck(admitted, resume, true);
        Future<JsonNode> pending = executor.submit(() -> send(actor, submit(ready), 200));
        Future<?> revoke;
        try {
            await(admitted);
            revoke = executor.submit(() -> changeSource("can_acquire=0", new CountDownLatch(0), new CountDownLatch(0)));
            awaitRowLockWait(data);
        } finally {
            resume.countDown();
        }
        assertThat(pending.get(10, TimeUnit.SECONDS).required("status").textValue()).isEqualTo("COMMITTED");
        revoke.get(10, TimeUnit.SECONDS);
        assertDenied(send(actor, submit(ready), 403), 403);
        assertHeadcount("5");
    }

    // Verifies: [AC-25] [INV-07].
    @ParameterizedTest(name = "AC-25 授权服务 {0} 时返回 503 并保持正式数据原样")
    @EnumSource(TransportFault.class)
    void failsClosedWhenTheAuthorizationTransportFails(TransportFault fault) throws Exception {
        JsonNode ready = prepareConfirmedUpdate();
        Map<String, List<Map<String, Object>>> before = snapshot();
        try (ServerSocket endpoint = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            CountDownLatch close = new CountDownLatch(1);
            Future<?> connection = executor.submit(() -> {
                try (Socket accepted = endpoint.accept()) {
                    assertThat(accepted.isConnected()).isTrue();
                    if (fault == TransportFault.TIMEOUT) {
                        await(close);
                    }
                }
                return null;
            });
            AuthorizationClient broken = new AuthorizationClient(URI.create("https://127.0.0.1:" + endpoint.getLocalPort()),
                    System.getenv("AUTHORIZATION_CLIENT_KEY_STORE"), System.getenv("AUTHORIZATION_CLIENT_KEY_STORE_PASSWORD"),
                    System.getenv("AUTHORIZATION_CLIENT_TRUST_STORE"), System.getenv("AUTHORIZATION_CLIENT_TRUST_STORE_PASSWORD"),
                    1500, 500);
            doAnswer(call -> {
                broken.check(call.getArgument(0), call.getArgument(1), call.getArgument(2));
                return null;
            }).doCallRealMethod().when(authorization).check(any(), eq(Long.toString(scope)), eq(SUBMIT));
            try {
                assertDenied(send(actor, submit(ready), 503), 503);
            } finally {
                close.countDown();
            }
            connection.get(10, TimeUnit.SECONDS);
        }
        assertUnchanged(before);
        assertHeadcount("3");
        assertThat(send(actor, submit(ready), 200).required("status").textValue()).isEqualTo("COMMITTED");
        assertHeadcount("5");
    }

    // Implements: [AC-24] [AC-25] [AC-27]. One visible source admits only its own rows and samples.
    @Test
    @DisplayName("AC-25 混合来源撤销一项许可后只计可见行，重传及提交被拒且零写入")
    void filtersMixedSourcesBeforePaginationAndWriting() throws Exception {
        data.update("INSERT INTO scope_source_policy (scope_id,source_id,can_acquire,retain_fields,display_fields) SELECT ?, source_id, can_acquire, retain_fields, display_fields "
                + "FROM scope_source_policy WHERE scope_id=102 AND source_id=202", scope);
        ObjectNode rows = (ObjectNode) files.required("rows");
        ObjectNode restricted = rows.required("differentIdentifiers").deepCopy();
        restricted.put("sourceChannel", "合成招聘公告乙").put("jobTitle", "合成受限职位乙");
        rows.set("restricted", restricted);
        MockMultipartFile input = file("restricted", "first");
        JsonNode batch = send(actor, multipart(batches()).file(input), 201);
        String path = batches() + "/" + batch.required("id").textValue();
        String mapping = path + "/mapping";
        JsonNode saved = send(actor, mappingWrite(batch.required("id").textValue(), selections(send(actor, get(mapping), 200))), 200);
        JsonNode ready = send(actor, multipart(path + "/preview").file(input)
                .param("revision", saved.required("revision").textValue()), 200);
        Map<String, List<Map<String, Object>>> before = snapshot();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            data.queryForObject("SELECT scope_id FROM scope_control WHERE scope_id=? FOR UPDATE", Long.class, scope);
            assertThat(data.update("UPDATE scope_source_policy SET can_acquire=0, retain_fields=JSON_ARRAY(), display_fields=JSON_ARRAY() WHERE scope_id=? AND source_id=202", scope)).isOne();
        });
        JsonNode page = send(observer, get(path + "/rows?page=1&size=1"), 200);
        assertThat(page.required("total").intValue()).isOne();
        assertThat(page.required("items").get(0).required("rowNumber").intValue()).isEqualTo(3);
        assertThat(send(observer, get(mapping), 200).toString()).doesNotContain("合成受限职位乙", "合成招聘公告乙");
        assertDenied(send(actor, multipart(path + "/preview").file(input)
                .param("revision", ready.required("revision").textValue()), 403), 403);
        assertDenied(send(actor, submit(ready), 403), 403);
        assertUnchanged(before);
    }

    private String login(String suffix) {
        String name = "t097_" + scope + "_" + suffix;
        users.update("INSERT INTO user_account (username, password_hash, status) VALUES (?, ?, 'ACTIVE')", name, PASSWORD_HASH);
        long id = users.queryForObject("SELECT id FROM user_account WHERE username=?", Long.class, name);
        accounts.add(id);
        users.update("INSERT INTO user_role (user_id, role_code) VALUES (?, 'DATA_ANALYST')", id);
        users.update("INSERT INTO scope_grant (user_id, scope_id) VALUES (?, ?)", id, scope);
        ObjectNode request = json.createObjectNode().put("username", name).put("password", PASSWORD);
        JsonNode result = new RestTemplate().postForObject(System.getenv("REVOCATION_TEST_USER_URL") + "/api/session",
                request, JsonNode.class);
        String token = Objects.requireNonNull(result, "登录响应缺失").required("accessToken").textValue();
        assertThat(token).isNotBlank();
        return token;
    }

    private JsonNode prepareConfirmedUpdate() throws Exception {
        JsonNode original = generate(observer, "first");
        send(observer, submit(original), 200);
        JsonNode preview = generate(actor, "headcountChange");
        assertThat(preview.required("status").textValue()).isEqualTo("REVIEW_REQUIRED");
        JsonNode ready = send(actor, confirm(preview.required("id").textValue(), preview.required("revision").textValue()), 200);
        assertThat(ready.required("status").textValue()).isEqualTo("READY");
        return ready;
    }

    private void pauseFinalCheck(CountDownLatch reached, CountDownLatch resume, boolean authorized) {
        doAnswer(call -> {
            if (authorized) {
                call.callRealMethod();
            }
            reached.countDown();
            await(resume);
            if (!authorized) {
                call.callRealMethod();
            }
            return null;
        }).when(authorization).check(any(), eq(Long.toString(scope)), eq(SUBMIT));
    }

    private void revoke(Revocation revocation) {
        long actorId = accounts.get(0);
        int changed;
        switch (revocation) {
            case ACCOUNT:
                changed = users.update("UPDATE user_account SET status='DISABLED' WHERE id=?", actorId);
                break;
            case ROLE:
                changed = users.update("DELETE FROM user_role WHERE user_id=? AND role_code='DATA_ANALYST'", actorId);
                break;
            case SCOPE:
                changed = users.update("DELETE FROM scope_grant WHERE user_id=? AND scope_id=?", actorId, scope);
                break;
            default:
                throw new AssertionError(revocation);
        }
        assertThat(changed).isEqualTo(1);
    }

    private void changeSource(String change, CountDownLatch written, CountDownLatch resume) {
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            assertThat(data.queryForObject("SELECT scope_id FROM scope_control WHERE scope_id=? FOR UPDATE",
                    Long.class, scope)).isEqualTo(scope);
            assertThat(data.update("UPDATE scope_source_policy SET " + change + " WHERE scope_id=? AND source_id=201",
                    scope)).isEqualTo(1);
            written.countDown();
            try {
                await(resume);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("来源用途撤销同步中断", interrupted);
            }
        });
    }

    private Map<String, List<Map<String, Object>>> snapshot() {
        return ImportDatabaseSnapshot.capture(data, scope);
    }

    private void assertUnchanged(Map<String, List<Map<String, Object>>> before) {
        assertThat(snapshot()).usingRecursiveComparison().isEqualTo(before);
    }

    private JsonNode send(String token, MockHttpServletRequestBuilder request, int expected) throws Exception {
        return json.readTree(mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsByteArray());
    }

    private static void assertDenied(JsonNode body, int status) {
        assertThat(body.required("code").textValue()).isEqualTo(HttpStatus.valueOf(status).name());
        assertThat(body.required("requestId").textValue()).isNotBlank();
        assertThat(body.has("batchId")).isFalse();
        assertThat(body.required("issues")).isEmpty();
    }

    private MockHttpServletRequestBuilder upload(String row) throws Exception {
        return multipart(batches()).file(file(row));
    }

    private MockMultipartFile file(String... rows) throws Exception {
        ArrayNode names = ((ObjectNode) files.required("cases")).putObject("revocation-test")
                .putObject("files").putArray("file");
        for (String row : rows) names.add(row);
        byte[] content = ImportCaseFiles.generate(files, "revocation-test", Format.CSV).get("file");
        return new MockMultipartFile("file", "review.csv", "text/csv", content);
    }

    // Implements: [AC-25] [AC-27] [AC-30]. Follow the same saved mapping and revision as the batch page.
    private JsonNode generate(String session, String row) throws Exception {
        JsonNode created = send(session, upload(row), 201);
        String id = created.required("id").textValue();
        JsonNode mapping = send(session, get(batches() + "/" + id + "/mapping"), 200);
        JsonNode saved = send(session, mappingWrite(id, selections(mapping)), 200);
        return send(session, reupload(row, id, saved.required("revision").textValue()), 200);
    }

    private MockHttpServletRequestBuilder mappingWrite(String id, ObjectNode body) {
        return put(batches() + "/" + id + "/mapping").contentType(MediaType.APPLICATION_JSON).content(body.toString());
    }

    private MockHttpServletRequestBuilder reupload(String row, String id, String revision) throws Exception {
        return multipart(batches() + "/" + id + "/preview").file(file(row)).param("revision", revision);
    }

    private MockHttpServletRequestBuilder submit(JsonNode batch) {
        return post(batches() + "/" + batch.required("id").textValue() + "/submit").contentType(MediaType.APPLICATION_JSON)
                .content(json.createObjectNode().put("revision", batch.required("revision").textValue()).toString());
    }

    private MockHttpServletRequestBuilder confirm(String id, String revision) {
        ObjectNode body = json.createObjectNode().put("revision", revision);
        body.putArray("confirmations").addObject().put("rowNumber", 2).put("field", "headcount").put("basis", "合成核验依据");
        return put(batches() + "/" + id + "/confirmations").contentType(MediaType.APPLICATION_JSON).content(body.toString());
    }

    private void assertHeadcount(String expected) throws Exception {
        JsonNode result = send(observer, get(publications() + "/" + publicationId()), 200);
        assertThat(result.required("fields").required("headcount").textValue()).isEqualTo(expected);
    }

    private String publicationId() {
        return Long.toString(data.queryForObject("SELECT id FROM recruitment_publication WHERE scope_id=?", Long.class, scope));
    }

    private String batches() {
        return "/api/scopes/" + scope + "/import-batches";
    }

    private String publications() {
        return "/api/scopes/" + scope + "/recruitment-publications";
    }
}
