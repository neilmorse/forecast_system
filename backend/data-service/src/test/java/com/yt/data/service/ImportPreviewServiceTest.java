package com.yt.data.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.ColumnMappingMapper;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.PublicationIdentityMapper;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.SuccessfulImportMapper;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.SourceUse;
import com.yt.data.parse.CsvImportParser;
import com.yt.data.parse.ExcelImportParser;
import com.yt.data.parse.UploadLimits;
import com.yt.data.security.AuthorizationClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static com.yt.data.security.AuthorizationClient.Action.PREVIEW;
import static com.yt.data.security.AuthorizationClient.Action.UPLOAD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImportPreviewServiceTest {
    private static final long SCOPE = 101L;
    private static final String SOURCE = "合成招聘公告甲";
    private static final String RETAINED = "[\"sourceChannel\",\"companyName\",\"jobTitle\",\"obtainedAt\","
            + "\"originalUrl\",\"provenance\",\"headcount\",\"publishedOn\",\"sourcePublicationNumber\","
            + "\"skillRequirements\",\"descriptionExcerpt\"]";
    private final AuthorizationClient authorization = mock(AuthorizationClient.class);
    private final SourcePolicyMapper scopes = mock(SourcePolicyMapper.class);
    private final ImportBatchMapper batches = mock(ImportBatchMapper.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final ObjectMapper json = new ObjectMapper();
    private final SourcePolicy sourcePolicy = new SourcePolicy(scopes, json);
    private final PublicationMapper publications = mock(PublicationMapper.class);
    private final PublicationQueryService publicationQueries = new PublicationQueryService(authorization, publications, scopes, sourcePolicy);
    private final ColumnMappingMapper columns = mock(ColumnMappingMapper.class);
    private final ImportBatchVisibility visibility = mock(ImportBatchVisibility.class);
    private final ImportPreviewService service = new ImportPreviewService(authorization, scopes,
            sourcePolicy, batches, new ReviewPreview(mock(PublicationIdentityMapper.class), publications,
            publicationQueries, sourcePolicy), new SuccessfulImports(mock(SuccessfulImportMapper.class), batches,
            new ImportBatchVisibility(batches, scopes, sourcePolicy, json, publicationQueries), sourcePolicy), transactions, json,
            new CsvImportParser(), new ExcelImportParser(), new ImportRowValidator(), new UploadLimits("1MB", "16MB", 10000, 4),
            columns, visibility);
    private final Jwt jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").subject("10101").build();

    @Test
    @DisplayName("AC-40 上传后仅用来源获准的技能文本匹配，重复表头等待确认")
    void matchesOnlyUniqueApprovedSkillColumns() throws Exception {
        String file = "来源渠道,技能要求,岗位描述\n" + SOURCE + ",K8s,技能：保密词\n" + SOURCE + ",SQL,技能：保密词\n";
        byte[] bytes = file.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Batch batch = new Batch();
        batch.scopeId = SCOPE;
        batch.revision = 1;
        batch.status = "MAPPING_REQUIRED";
        batch.fileDigest = MessageDigest.getInstance("SHA-256").digest(bytes);
        when(batches.findBatch(SCOPE, 50)).thenReturn(Optional.of(batch));
        when(visibility.canReadMapping(any(), org.mockito.ArgumentMatchers.anyLong(), any())).thenReturn(true);
        SourcePolicyMapper.DisplayPolicy policy = new SourcePolicyMapper.DisplayPolicy();
        policy.sourceId = 201;
        policy.displayFields = "[\"skillRequirements\"]";
        when(scopes.modelPolicies(SCOPE)).thenReturn(java.util.Collections.singletonList(policy));
        ColumnMappingMapper.StoredColumn source = tagColumn(1, "sourceChannel");
        ColumnMappingMapper.StoredColumn skill = tagColumn(2, "skillRequirements");
        ColumnMappingMapper.StoredColumn description = tagColumn(3, "descriptionExcerpt");
        when(columns.findColumns(SCOPE, 50)).thenReturn(java.util.Arrays.asList(source, skill, description));
        assertThat(service.tagTexts(jwt, SCOPE, 50, 1, "standard.csv", input(bytes))).containsExactly("K8s", "SQL");
        description.targetField = "skillRequirements";
        assertThat(service.tagTexts(jwt, SCOPE, 50, 1, "standard.csv", input(bytes))).isEmpty();
    }

    @Test
    @DisplayName("AC-40 无来源文件使用正式预览，允许提交并保留职位描述")
    void preparesSourceFreeFileForSubmission() throws Exception {
        String csv = "企业名称,岗位名称,职位描述\n合成甲,工程师,负责 K8s 集群\n合成乙,测试员,联系电话：13800000001\n";
        byte[] bytes = csv.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Batch batch = new Batch();
        batch.scopeId = SCOPE;
        batch.id = 50;
        batch.uploadedBy = 10101;
        batch.revision = 2;
        batch.status = "PENDING_VALIDATION";
        batch.fileDigest = MessageDigest.getInstance("SHA-256").digest(bytes);
        when(batches.findBatch(SCOPE, 50)).thenReturn(Optional.of(batch));
        when(batches.lockBatch(SCOPE, 50)).thenReturn(Optional.of(batch));
        when(visibility.canReadMapping(any(), org.mockito.ArgumentMatchers.anyLong(), any())).thenReturn(true);
        ColumnMappingMapper.StoredColumn company = tagColumn(1, "companyName");
        ColumnMappingMapper.StoredColumn job = tagColumn(2, "jobTitle");
        ColumnMappingMapper.StoredColumn description = tagColumn(3, null);
        company.confirmed = job.confirmed = true;
        when(columns.findColumns(SCOPE, 50)).thenReturn(java.util.Arrays.asList(company, job, description));
        assertThat(service.tagTexts(jwt, SCOPE, 50, 2, "standard.csv", input(bytes))).containsExactly("负责 K8s 集群");
        description.confirmed = true;
        description.targetField = "descriptionExcerpt";
        when(scopes.findSourceUse(SCOPE, SourcePolicy.FILE_CHANNEL)).thenReturn(Optional.of(new SourceUse(202,true,RETAINED,RETAINED)));
        when(batches.updatePreview(any())).thenReturn(1);
        when(columns.updateSamples(org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyInt(),any())).thenReturn(1);
        ImportBatchResult result = service.preview(jwt, SCOPE, 50, 2, "standard.csv", input(bytes));
        assertThat(result.batch.status).isEqualTo("READY");
        assertThat(result.insertCount).isEqualTo(2);
        ArgumentCaptor<Row> captured = ArgumentCaptor.forClass(Row.class);
        verify(batches,times(2)).insertRow(captured.capture());
        assertThat(captured.getAllValues().get(0).obtainedAt).isNull();
        assertThat(captured.getAllValues().get(0).fields).contains("负责 K8s 集群");
        assertThat(captured.getAllValues().get(1).fields).doesNotContain("13800000001");
        assertThat(service.tagTexts(jwt, SCOPE, 50, batch.revision, "standard.csv", input(bytes))).isEmpty();
    }

    private static ColumnMappingMapper.StoredColumn tagColumn(int index, String target) {
        ColumnMappingMapper.StoredColumn column = new ColumnMappingMapper.StoredColumn();
        column.sourceIndex = index;
        column.targetField = target;
        column.matchMethod = com.yt.data.parse.ImportTemplate.MatchMethod.SAME_NAME;
        return column;
    }

    @BeforeEach
    void preparesScopeAndGeneratedBatchIds() {
        when(scopes.lockScope(SCOPE)).thenReturn(Optional.of(SCOPE));
        when(scopes.findSourceUse(SCOPE, SOURCE)).thenReturn(Optional.of(new SourceUse(201, true, RETAINED, RETAINED)));
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        AtomicLong ids = new AtomicLong(50);
        when(batches.insertBatch(any())).thenAnswer(invocation -> {
            Batch batch = invocation.getArgument(0);
            batch.id = ids.incrementAndGet();
            return 1;
        });
        when(batches.insertRow(any())).thenReturn(1);
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-02] [AC-25]
    @ParameterizedTest(name = "AC-02/AC-25 {0} 先判权再解析，并在范围锁内复核授权和来源")
    @ValueSource(strings = {"valid.csv", "valid.xlsx"})
    void preparesAReadyPreviewUnderReadCommittedWithTheOriginalFileDigest(String filename) throws Exception {
        byte[] bytes = fixture(filename);
        InputStream input = spy(new ByteArrayInputStream(bytes));

        ImportBatchResult result = assertDoesNotThrow(() -> service.preview(jwt, SCOPE, filename, input));

        assertThat(result.batch.status).isEqualTo("READY");
        assertThat(result.batch.uploadedBy).isEqualTo(10101);
        assertThat(result.batch.fileDigest).containsExactly(MessageDigest.getInstance("SHA-256").digest(bytes));
        assertThat(result.insertCount).isEqualTo(2);
        assertThat(result.errorRows).isZero();
        ArgumentCaptor<TransactionDefinition> isolation = ArgumentCaptor.forClass(TransactionDefinition.class);
        InOrder order = inOrder(authorization, input, transactions, scopes, batches);
        order.verify(authorization).check(jwt, "101", UPLOAD);
        order.verify(input, times(2)).read(any(byte[].class));
        order.verify(transactions).getTransaction(isolation.capture());
        order.verify(scopes).lockScope(SCOPE);
        order.verify(authorization).check(jwt, "101", PREVIEW);
        order.verify(scopes, times(2)).findSourceUse(SCOPE, SOURCE);
        order.verify(batches).insertBatch(result.batch);
        assertThat(isolation.getValue().getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    // Implements: [REQ-01] [AC-25]
    @Test
    @DisplayName("AC-25 无上传权限时拒绝读取文件，锁内失权也禁止保存预览")
    void refusesTheUploadOrPreviewWhenCurrentAuthorizationIsDenied() throws IOException {
        ResponseStatusException denied = new ResponseStatusException(HttpStatus.FORBIDDEN);
        doThrow(denied).when(authorization).check(jwt, "102", UPLOAD);
        InputStream untouched = mock(InputStream.class);
        assertThatThrownBy(() -> service.preview(jwt, 102, "valid.csv", untouched)).isSameAs(denied);
        verifyNoInteractions(untouched, transactions, batches);

        doThrow(denied).when(authorization).check(jwt, "101", PREVIEW);
        assertThatThrownBy(() -> service.preview(jwt, SCOPE, "valid.csv", input(fixture("valid.csv"))))
                .isSameAs(denied);
        verify(scopes).lockScope(SCOPE);
        verifyNoInteractions(batches);
    }

    // Implements: [REQ-02] [INV-07] [AC-02] [AC-18]
    @Test
    @DisplayName("AC-18 百行三错与坏表头各自退回且零生效新增，更正文件可新建批次")
    void rejectsInvalidRowsOrHeadersAndAllowsACorrectedFile() throws IOException {
        ImportBatchResult rejected = assertDoesNotThrow(
                () -> service.preview(jwt, SCOPE, "invalid-100.csv", input(fixture("invalid-100.csv"))));
        assertThat(rejected.batch.status).isEqualTo("REJECTED");
        assertThat(rejected.insertCount).isZero();
        assertThat(rejected.errorRows).isEqualTo(3);
        ArgumentCaptor<Row> rows = ArgumentCaptor.forClass(Row.class);
        verify(batches, times(100)).insertRow(rows.capture());
        List<Row> saved = rows.getAllValues();
        assertThat(saved.get(6).issues).contains("INVALID_FIELD", "companyName", "企业名称必填");
        assertThat(saved.get(43).issues).contains("INVALID_FIELD", "headcount", "招聘人数须为正整数或留空");
        assertThat(saved.get(90).issues).contains("INVALID_FIELD", "岗位名称必填");

        ImportBatchResult badHeader = assertDoesNotThrow(() -> service.preview(jwt, SCOPE, "invalid.csv",
                input("坏表头".getBytes(StandardCharsets.UTF_8))));
        assertThat(badHeader.batch.status).isEqualTo("REJECTED");
        assertThat(badHeader.batch.issues).contains("表头");
        assertThat(badHeader.insertCount).isZero();
        verify(batches, times(100)).insertRow(any());

        ImportBatchResult corrected = assertDoesNotThrow(
                () -> service.preview(jwt, SCOPE, "valid.csv", input(fixture("valid.csv"))));
        assertThat(corrected.batch.id).isNotEqualTo(rejected.batch.id);
        assertThat(corrected.batch.status).isEqualTo("READY");
    }

    // Implements: [REQ-02] [INV-01] [AC-24] [AC-25]
    @Test
    @DisplayName("AC-24/AC-25 只保存获准字段及脱敏片段，范围外来源整体拒绝")
    void retainsOnlyTheApprovedProjectionAndDeniesAnOutOfScopeSource() throws IOException {
        String csv = new String(fixture("valid.csv"), StandardCharsets.UTF_8)
                .replace("整理招聘数据并核对出处。", "\"技能：统计分析\n联系：analyst@example.test\"");
        assertDoesNotThrow(() -> service.preview(jwt, SCOPE, "valid.csv", input(csv.getBytes(StandardCharsets.UTF_8))));
        ArgumentCaptor<Row> rows = ArgumentCaptor.forClass(Row.class);
        verify(batches, times(2)).insertRow(rows.capture());
        assertThat(rows.getAllValues().get(0).fields).contains("descriptionExcerpt", "统计分析")
                .doesNotContain("analyst@example.test", "jobDescription", "region");

        when(scopes.findSourceUse(SCOPE, SOURCE)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.preview(jwt, SCOPE, "valid.csv", input(fixture("valid.csv"))))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        problem -> assertThat(problem.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(batches, times(1)).insertBatch(any());
    }

    private static byte[] fixture(String name) throws IOException {
        return Files.readAllBytes(Paths.get("..", "..", "tests", "fixtures", "imports", name));
    }

    private static InputStream input(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }
}
