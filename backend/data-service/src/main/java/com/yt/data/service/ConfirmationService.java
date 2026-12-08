package com.yt.data.service;

import com.yt.data.mapper.ConfirmationMapper;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.security.AuthorizationClient;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;

import static com.yt.data.security.AuthorizationClient.Action.CONFIRM;
import static com.yt.data.service.ImportPreviewService.importTransaction;
import static com.yt.data.service.ImportPreviewService.lockScope;
import static com.yt.data.service.ImportPreviewService.requireOne;
import static com.yt.data.service.ImportPreviewService.userId;

@Service
public class ConfirmationService {
    private final ImportBatchMapper batches;
    private final AuthorizationClient authorization;
    private final SourcePolicyMapper scopes;
    private final ConfirmationMapper confirmations;
    private final ImportBatchVisibility visibility;
    private final SourcePolicy sourcePolicy;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public ConfirmationService(ImportBatchMapper batches, AuthorizationClient authorization, SourcePolicyMapper scopes,
                               ConfirmationMapper confirmations, ImportBatchVisibility visibility, SourcePolicy sourcePolicy,
                               PlatformTransactionManager transactions, Clock clock) {
        this.batches = batches;
        this.authorization = authorization;
        this.scopes = scopes;
        this.confirmations = confirmations;
        this.visibility = visibility;
        this.sourcePolicy = sourcePolicy;
        this.transaction = importTransaction(transactions);
        this.clock = clock;
    }

    // Implements: [AC-21] [AC-22] [AC-25] [INV-01]. Validate the complete replacement before changing stored confirmations.
    public Batch replace(Jwt jwt, long scopeId, long batchId, long revision, List<Confirmation> requested) {
        return transaction.execute(status -> {
            lockScope(scopes, scopeId);
            Optional<Batch> locked = batches.lockBatch(scopeId, batchId);
            authorization.check(jwt, Long.toString(scopeId), CONFIRM);
            Batch batch = locked.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            Map<Long, DisplayPolicy> policies = visibility.policies(scopeId);
            visibility.project(batch, policies, jwt.getSubject()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            if (batch.revision != revision) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "BATCH_REVISION_CONFLICT");
            }
            if (!"READY".equals(batch.status) && !"REVIEW_REQUIRED".equals(batch.status)) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "导入批次不可核验");
            }
            List<FieldChange> changes = batches.findChanges(scopeId, batchId);
            // Implements: [AC-21] [AC-25] [AC-30]. Replacement includes fields omitted from the request.
            if (changes.stream().anyMatch(change -> !sourcePolicy.canConfirm(change, policies)
                    || !sourcePolicy.canCheckEvidence(change, policies))) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许核验");
            }
            Map<FieldChange, String> accepted = new LinkedHashMap<>();
            for (Confirmation request : requested) {
                FieldChange change = changes.stream().filter(value -> value.rowNumber == request.rowNumber
                        && value.field.equals(request.field)).findFirst()
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "核验字段不属于当前预览"));
                if (SourcePolicy.containsContactLine(request.basis)) {
                    throw new RestrictedBasis(request.rowNumber, request.field);
                }
                if (request.basis == null || request.basis.codePoints()
                        .allMatch(point -> Character.isWhitespace(point) || Character.isSpaceChar(point))
                        || accepted.putIfAbsent(change, request.basis.trim()) != null) {
                    throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "核验依据为空或字段重复");
                }
            }
            long confirmedBy = userId(jwt);
            LocalDateTime confirmedAt = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
            for (FieldChange change : changes) {
                String basis = accepted.get(change);
                if (!Objects.equals(basis, change.basis)) {
                    requireOne(confirmations.confirm(scopeId, batchId, change.rowNumber, change.field, basis,
                            basis == null ? null : confirmedBy, basis == null ? null : confirmedAt), "保存字段核验依据");
                }
            }
            String nextStatus = accepted.size() == changes.size() ? "READY" : "REVIEW_REQUIRED";
            requireOne(confirmations.revise(scopeId, batchId, revision, nextStatus, confirmedAt), "递增核验批次修订号");
            batch.revision++;
            batch.status = nextStatus;
            batch.processedAt = confirmedAt;
            return batch;
        });
    }

    public static final class RestrictedBasis extends RuntimeException {
        public final int rowNumber;
        public final String field;

        RestrictedBasis(int rowNumber, String field) {
            super("核验依据含受限联系信息，请更正后重提");
            this.rowNumber = rowNumber;
            this.field = field;
        }
    }

    public static final class Confirmation {
        public final int rowNumber;
        public final String field;
        public final String basis;

        public Confirmation(int rowNumber, String field, String basis) {
            this.rowNumber = rowNumber;
            this.field = field;
            this.basis = basis;
        }
    }
}
