package com.yt.data.mapper;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

public final class ImportLockTestSupport {
    private ImportLockTestSupport() {
    }

    public static void await(CountDownLatch signal) throws InterruptedException {
        assertThat(signal.await(10, TimeUnit.SECONDS)).as("等待并发测试同步点").isTrue();
    }

    public static void awaitRowLockWait(JdbcTemplate jdbc) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Integer waits = jdbc.queryForObject("SHOW GLOBAL STATUS LIKE 'Innodb_row_lock_current_waits'",
                    (result, row) -> result.getInt(2));
            if (waits != null && waits > 0) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("专用 MySQL 测试库中未观察到 InnoDB 行锁等待");
    }
}
