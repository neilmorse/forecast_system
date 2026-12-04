package com.yt.data.parse;

import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Semaphore;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

@Component
public final class UploadLimits {
    private final long maxFileBytes;
    private final long maxExpandedBytes;
    private final int maxDataRows;
    private final Semaphore activeParses;

    public UploadLimits(@Value("${spring.servlet.multipart.max-file-size:1MB}") String maxFileSize,
                        @Value("${import.upload.max-expanded-size:16MB}") String maxExpandedSize,
                        @Value("${import.upload.max-data-rows:10000}") int maxDataRows,
                        @Value("${import.upload.max-concurrent-parses:4}") int maxConcurrentParses) {
        this.maxFileBytes = DataSize.parse(maxFileSize).toBytes();
        this.maxExpandedBytes = DataSize.parse(maxExpandedSize).toBytes();
        if (maxFileBytes <= 0 || maxFileBytes >= Integer.MAX_VALUE || maxExpandedBytes <= 0
                || maxDataRows <= 0 || maxConcurrentParses <= 0) {
            throw new IllegalArgumentException("导入文件、解压量、数据行和并发解析上限须为正数，文件上限须可在内存中缓冲");
        }
        this.maxDataRows = maxDataRows;
        this.activeParses = new Semaphore(maxConcurrentParses);
    }

    // Implements: [AC-18] [AC-24]. Acquire before reading the file and release after parsing.
    public void acquire() {
        if (!activeParses.tryAcquire()) {
            throw exceeded("并发解析已达到上限");
        }
    }

    public void release() {
        activeParses.release();
    }

    public int maxDataRows() {
        return maxDataRows;
    }

    public byte[] readFile(InputStream input) throws IOException {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int read; (read = input.read(buffer)) != -1;) {
            if ((long) file.size() + read > maxFileBytes) {
                throw exceeded("导入文件超过上传上限");
            }
            file.write(buffer, 0, read);
        }
        return file.toByteArray();
    }

    // Implements: [AC-18] [AC-24]. Count expanded bytes before POI materializes any workbook entries.
    public void checkWorkbook(byte[] file) throws IOException {
        long expanded = 0;
        int entries = 0;
        byte[] buffer = new byte[8192];
        try (ZipInputStream workbook = new ZipInputStream(new ByteArrayInputStream(file))) {
            for (ZipEntry entry; (entry = workbook.getNextEntry()) != null;) {
                if (++entries > ZipSecureFile.getMaxFileCount()) {
                    throw exceeded("Excel 文件项超过处理上限");
                }
                long entrySize = 0;
                for (int read; (read = workbook.read(buffer)) != -1;) {
                    expanded += read;
                    entrySize += read;
                    if (expanded > maxExpandedBytes || entrySize > ZipSecureFile.getMaxEntrySize()) {
                        throw exceeded("Excel 解压量超过处理上限");
                    }
                }
                if (entrySize > ZipSecureFile.getGraceEntrySize()
                        && entry.getCompressedSize() / (double) entrySize < ZipSecureFile.getMinInflateRatio()) {
                    throw exceeded("Excel 压缩比超过处理上限");
                }
            }
        } catch (ZipException | EOFException malformed) {
            throw new ImportTemplateException(1, "Excel 文件格式无效", malformed);
        }
        if (entries == 0) {
            throw new ImportTemplateException(1, "Excel 文件格式无效");
        }
    }

    static void checkRow(int rowNumber, int maxDataRows) {
        if (rowNumber - 1 > maxDataRows) {
            throw exceeded("导入文件超过数据行上限");
        }
    }

    private static ResponseStatusException exceeded(String reason) {
        return new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, reason);
    }
}
