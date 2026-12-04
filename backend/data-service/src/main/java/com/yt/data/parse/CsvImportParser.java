package com.yt.data.parse;

import org.apache.commons.csv.CSVException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.io.input.BOMInputStream;
import org.apache.commons.io.input.CloseShieldInputStream;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public final class CsvImportParser {
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder().setIgnoreEmptyLines(false).get();

    // Implements: [REQ-02] [AC-02] [AC-18]
    public List<ImportRow> parse(InputStream input) throws IOException {
        return parse(input, Integer.MAX_VALUE);
    }

    public List<ImportRow> parse(InputStream input, int maxDataRows) throws IOException {
        int rowNumber = 1;
        try (Reader reader = new InputStreamReader(BOMInputStream.builder()
                .setInputStream(CloseShieldInputStream.wrap(input)).get(), StandardCharsets.UTF_8.newDecoder());
             CSVParser csv = CSVParser.builder().setReader(reader).setFormat(FORMAT).get()) {
            Iterator<CSVRecord> records = csv.iterator();
            if (!records.hasNext()) {
                throw new ImportTemplateException(rowNumber, "第 1 行缺少表头");
            }
            Map<Integer, String> fieldsByColumn = ImportTemplate.fieldsByColumn(records.next().toList());
            List<ImportRow> rows = new ArrayList<>();
            rowNumber++;
            while (records.hasNext()) {
                UploadLimits.checkRow(rowNumber, maxDataRows);
                Map<String, String> fields = readFields(records.next(), fieldsByColumn, rowNumber);
                if (!fields.isEmpty()) {
                    rows.add(new ImportRow(rowNumber, fields));
                }
                rowNumber++;
            }
            return rows;
        } catch (IOException | UncheckedIOException failure) {
            IOException cause = failure instanceof IOException ? (IOException) failure : ((UncheckedIOException) failure).getCause();
            if (cause instanceof CharacterCodingException) {
                throw new ImportTemplateException(rowNumber, "CSV 文件须使用 UTF-8 编码", cause);
            }
            if (cause instanceof CSVException) {
                throw new ImportTemplateException(rowNumber, "CSV 第 " + rowNumber + " 行格式无效", cause);
            }
            throw cause;
        }
    }

    private static Map<String, String> readFields(CSVRecord record, Map<Integer, String> fieldsByColumn, int rowNumber) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (int column = 0; column < record.size(); column++) {
            String value = record.get(column);
            if (value.trim().isEmpty()) {
                continue;
            }
            String field = fieldsByColumn.get(column);
            if (field == null) {
                throw new ImportTemplateException(rowNumber, "第 " + (column + 1) + " 列有数据但缺少表头");
            }
            fields.put(field, value);
        }
        return fields;
    }
}
