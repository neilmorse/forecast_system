package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.ColumnMappingMapper;
import com.yt.data.mapper.ColumnMappingMapper.StoredColumn;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.parse.ImportTemplate.ColumnMapping;
import com.yt.data.parse.ImportTemplate.MatchMethod;
import com.yt.data.parse.ImportTemplateException;
import com.yt.data.security.AuthorizationClient;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.codec.Hex;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.yt.data.security.AuthorizationClient.Action.READ_MAPPING;
import static com.yt.data.security.AuthorizationClient.Action.SAVE_MAPPING;
import static com.yt.data.service.ImportPreviewService.requireOne;
import static com.yt.data.service.ImportSubmitService.BATCH_REVISION_CONFLICT;

@Service
public class MappingService {
    private static final TypeReference<List<StoredSample>> SAMPLES = new TypeReference<List<StoredSample>>() { };
    // Implements: [REQ-02] [AC-24] [AC-27]. Approved synthetic field definition in plan.md §4.
    private static final byte[] JOB_CODE_FILE = Hex.decode("3159d47b250de44dc41b26eed1777c0b95faed0c156d5fa0354f604920ece0f1");
    private static final String JOB_CODE_BASIS = "合成授权交付表第 7 列的字段说明：每次招聘发布分配独立且不复用的编号";
    private final SourcePolicyMapper scopes;
    private final AuthorizationClient authorization;
    private final ImportBatchMapper batches;
    private final ColumnMappingMapper mappings;
    private final ImportBatchVisibility visibility;
    private final SourcePolicy sourcePolicy;
    private final ObjectMapper json;

    public MappingService(AuthorizationClient authorization, ImportBatchMapper batches, ColumnMappingMapper mappings,
                          ImportBatchVisibility visibility, SourcePolicy sourcePolicy, ObjectMapper json, SourcePolicyMapper scopes) {
        this.scopes = scopes;
        this.authorization = authorization;
        this.batches = batches;
        this.mappings = mappings;
        this.visibility = visibility;
        this.sourcePolicy = sourcePolicy;
        this.json = json;
    }

    // Implements: [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27]
    @Transactional(readOnly = true)
    public BatchMapping read(Jwt jwt, long scopeId, long batchId) {
        long actor = ImportPreviewService.userId(jwt);
        authorization.check(jwt, Long.toString(scopeId), READ_MAPPING);
        Batch batch = batches.findBatch(scopeId, batchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Map<Long, DisplayPolicy> policies = visibility.policies(scopeId);
        if (!visibility.canReadMapping(batch, actor, policies)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return view(batch, mappings.findColumns(scopeId, batchId), policies);
    }

    // Implements: [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27] [AC-28].
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BatchMapping save(Jwt jwt, long scopeId, long batchId, long revision, List<ColumnSelection> choices) {
        long actor = ImportPreviewService.userId(jwt);
        ImportPreviewService.lockScope(scopes, scopeId);
        Optional<Batch> locked = batches.lockBatch(scopeId, batchId);
        authorization.check(jwt, Long.toString(scopeId), SAVE_MAPPING);
        Batch batch = locked.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Map<Long, DisplayPolicy> policies = visibility.policies(scopeId);
        if (!visibility.canReadMapping(batch, actor, policies)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (revision != batch.revision) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, BATCH_REVISION_CONFLICT);
        }
        if ("COMMITTED".equals(batch.status) || "REJECTED".equals(batch.status)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "终态批次不可修改映射");
        }
        List<StoredColumn> stored = mappings.findColumns(scopeId, batchId);
        if (stored.isEmpty() || stored.size() != choices.size()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "须提交本文件整组列选择");
        }
        List<String> headers = stored.stream().map(column -> column.sourceName).collect(Collectors.toList());
        List<ColumnMapping> selected;
        try {
            selected = ColumnSelection.selectedColumns(headers, choices);
        } catch (ImportTemplateException invalid) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "列选择无效", invalid);
        }

        String[] bases = new String[stored.size()];
        boolean sourceChanged = false;
        for (ColumnSelection choice : choices) {
            int index = choice.sourceIndex - 1;
            StoredColumn previous = stored.get(index);
            if (previous.sourceIndex != choice.sourceIndex) {
                throw new IllegalStateException("本批源列位置不连续");
            }
            bases[index] = approvedBasis(batch.fileDigest, previous, choice);
            if ("sourceChannel".equals(previous.targetField) != "sourceChannel".equals(choice.targetField)) {
                sourceChanged = true;
            }
        }
        boolean changed = false;
        for (int i = 0; i < stored.size(); i++) {
            StoredColumn previous = stored.get(i);
            ColumnMapping next = selected.get(i);
            boolean targetChanged = !Objects.equals(previous.targetField, next.targetField);
            boolean clearSamples = (sourceChanged || targetChanged) && !"[]".equals(previous.samples);
            if (previous.confirmed && !targetChanged && !clearSamples && Objects.equals(previous.identityBasis, bases[i])) {
                continue;
            }
            previous.targetField = next.targetField;
            previous.matchMethod = next.matchMethod;
            previous.confirmed = true;
            previous.identityBasis = bases[i];
            if (clearSamples) {
                previous.samples = "[]";
            }
            requireOne(mappings.confirmColumn(scopeId, batchId, previous), "保存本批列选择");
            changed = true;
        }
        if (changed) {
            requireOne(mappings.revise(scopeId, batchId, revision, ImportPreviewService.nowUtc()), "递增映射修订号");
            batch.revision++;
        }
        return view(batch, stored, policies);
    }

    private static String approvedBasis(byte[] digest, StoredColumn column, ColumnSelection choice) {
        boolean jobCode = "岗位编码".equals(column.sourceName) && "sourcePublicationNumber".equals(choice.targetField);
        if (!jobCode && choice.identityBasis == null) {
            return null;
        }
        if (jobCode && column.sourceIndex == 7 && Arrays.equals(digest, JOB_CODE_FILE)
                && JOB_CODE_BASIS.equals(choice.identityBasis)) {
            return JOB_CODE_BASIS;
        }
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "无法核对本列的发布编号识别依据");
    }

    private BatchMapping view(Batch batch, List<StoredColumn> stored, Map<Long, DisplayPolicy> policies) {
        List<Column> columns = new ArrayList<>();
        for (StoredColumn column : stored) {
            columns.add(new Column(column, sampleValues(column, policies)));
        }
        return new BatchMapping(batch, columns);
    }

    private List<String> sampleValues(StoredColumn column, Map<Long, DisplayPolicy> policies) {
        if (column.targetField == null) {
            return Collections.emptyList();
        }
        List<StoredSample> samples;
        try {
            samples = json.readValue(column.samples, SAMPLES);
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("源列 " + column.sourceIndex + " 的映射示例结构无效", invalid);
        }
        List<String> values = new ArrayList<>();
        for (StoredSample sample : samples) {
            if (sourcePolicy.canDisplaySample(policies.get(sample.sourceId), column.targetField)) {
                if (sample.value == null) {
                    throw new IllegalStateException("源列 " + column.sourceIndex + " 的映射示例缺少值");
                }
                values.add(sample.value);
            }
        }
        return values;
    }

    private static final class StoredSample {
        public Long sourceId;
        public String value;
    }

    public static final class BatchMapping {
        public final long batchId;
        public final long revision;
        public final List<Column> columns;

        BatchMapping(Batch batch, List<Column> columns) {
            this.batchId = batch.id;
            this.revision = batch.revision;
            this.columns = columns;
        }
    }

    public static final class Column {
        public final int sourceIndex;
        public final String sourceName;
        public final String targetField;
        public final MatchMethod matchMethod;
        public final boolean confirmed;
        public final List<String> sampleValues;

        Column(StoredColumn stored, List<String> sampleValues) {
            this.sourceIndex = stored.sourceIndex;
            this.sourceName = SourcePolicy.approvedSourceName(stored.sourceName);
            this.targetField = stored.targetField;
            this.matchMethod = stored.matchMethod;
            this.confirmed = stored.confirmed;
            this.sampleValues = sampleValues;
        }
    }
}
