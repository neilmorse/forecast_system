package com.yt.data.service;

import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.parse.ImportCaseFiles.Format;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static com.yt.data.security.AuthorizationClient.Action.PREVIEW;
import static com.yt.data.security.AuthorizationClient.Action.SUBMIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;

class SuccessfulImportTest extends ReviewServiceTestSupport {
    // Verifies: [AC-19] [INV-07].
    @ParameterizedTest(name = "AC-19 {0} 同范围同字节重传和重提返回原已生效批次")
    @EnumSource(Format.class)
    void reusesTheOriginalSuccessfulFileForBothEntryPoints(Format format) throws Exception {
        byte[] bytes = file("same-successful-file", "original", format);
        Batch first = preview(scope, bytes, format);
        Batch secondOpen = preview(scope, bytes, format);
        assertThat(secondOpen.id).isNotEqualTo(first.id);
        assertThat(commit(first).status).isEqualTo("COMMITTED");

        Batch reuploaded = preview(scope, bytes, format);
        assertThat(reuploaded.id).isEqualTo(first.id);
        assertThat(reuploaded.status).isEqualTo("COMMITTED");
        assertThat(commit(secondOpen).id).isEqualTo(first.id);
        assertThat(commit(first).id).isEqualTo(first.id);
        assertThat(count("import_batch", scope)).isEqualTo(2);
        assertThat(count("recruitment_publication", scope)).isEqualTo(1);
        assertThat(count("publication_source", scope)).isEqualTo(1);
        assertThat(count("successful_import", scope)).isEqualTo(1);
    }

    // Verifies: [AC-19] [AC-25].
    @Test
    @DisplayName("AC-19/25 不同范围的相同文件独立生效，前次退回不占用成功键")
    void isolatesRangesAndDoesNotRegisterRejectedFiles() throws Exception {
        long other = newScope();
        byte[] rejected = file("same-batch-content-conflict", "conflicting-headcount", Format.CSV);
        Batch firstRejected = preview(scope, rejected, Format.CSV);
        assertThat(firstRejected.status).isEqualTo("REJECTED");
        assertThat(preview(scope, rejected, Format.CSV).id).isNotEqualTo(firstRejected.id);
        if (tableExists("successful_import")) {
            assertThat(count("successful_import", scope)).isZero();
        }
        byte[] bytes = file("same-successful-file", "original", Format.CSV);
        Batch first = commit(preview(scope, bytes, Format.CSV));
        Batch otherBatch = preview(other, bytes, Format.CSV);
        assertThat(otherBatch.status).isEqualTo("READY");
        assertThat(commit(otherBatch).id).isNotEqualTo(first.id);
        assertThat(count("recruitment_publication", scope)).isEqualTo(1);
        assertThat(count("recruitment_publication", other)).isEqualTo(1);
    }

    // Verifies: [AC-25] [INV-01].
    @Test
    @DisplayName("AC-25 账号或来源用途已撤权时重传及重提均不披露原成功批次")
    void deniesReplaysAfterAuthorizationOrSourceRevocation() throws Exception {
        byte[] bytes = file("same-successful-file", "original", Format.CSV);
        Batch approved = commit(preview(scope, bytes, Format.CSV));
        ResponseStatusException denied = new ResponseStatusException(HttpStatus.FORBIDDEN);
        doThrow(denied).when(authorization).check(jwt, Long.toString(scope), PREVIEW);
        doThrow(denied).when(authorization).check(jwt, Long.toString(scope), SUBMIT);
        assertThatThrownBy(() -> preview(scope, bytes, Format.CSV)).isSameAs(denied);
        assertThatThrownBy(() -> commit(approved)).isSameAs(denied);
        org.mockito.Mockito.reset(authorization);
        jdbc.update("UPDATE scope_source_policy SET can_acquire=0 WHERE scope_id=? AND source_id=201", scope);
        assertThatThrownBy(() -> preview(scope, bytes, Format.CSV)).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> commit(approved)).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(count("import_batch", scope)).isEqualTo(1);
    }
}
