package com.yt.data.service;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class ScheduledSourcesTest {
    @Test @DisplayName("AC-13/AC-17 来源仅因授权失效、拒绝或限流暂停，内部错误保留重试能力")
    void pauseConditions() {
        assertThat(ScheduledSources.pauseReason("AUTH_EXPIRED")).isTrue();
        assertThat(ScheduledSources.pauseReason("DENIED")).isTrue();
        assertThat(ScheduledSources.pauseReason("RATE_LIMIT")).isTrue();
        assertThat(ScheduledSources.pauseReason("IMPORT_FAILED")).isFalse();
    }
}
