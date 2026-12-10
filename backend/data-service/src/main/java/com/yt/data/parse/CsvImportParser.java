package com.yt.data.parse;

import com.yt.data.service.ColumnSelection;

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
import java.util.function.Function;

@Component
public final class CsvImportParser {
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder().setIgnoreEmptyLines(false).get();

    // Implements: [REQ-02] [AC-02] [AC-18]
    public List<ImportRow> parse(InputStream input) throws IOException {
        return parse(input, Integer.MAX_VALUE);
    }

    public List<ImportRow> parse(InputStream input, int maxDataRows) throws IOException {
        return read(input, maxDataRows, ImportTemplate::fieldsByColumn);
    }

    // Implements: [REQ-02] [AC-27]. Supply column selections for the source headers in file order.
    public List<ImportRow> parse(InputStream input, int maxDataRows,
                                 Function<List<String>, Map<Integer, String>> selectColumns) throws IOException {
        return read(input, maxDataRows, headers -> ImportTemplate.selectedFields(headers, selectColumns.apply(headers)));
    }

    // Implements: [REQ-02] [AC-27]. Read using the identity basis supplied for each source position.
    public List<ImportRow> parse(InputStream input, int maxDataRows, List<ColumnSelection> choices) throws IOException {
        return read(input, maxDataRows, headers -> ColumnSelection.importFields(headers, choices));
    }

    private List<ImportRow> read(InputStream input, int maxDataRows,
                                 Function<List<String>, Map<Integer, String>> selectColumns) throws IOException {
        int rowNumber = 1;
        try (Reader reader = new InputStreamReader(BOMInputStream.builder()
                .setInputStream(CloseShieldInputStream.wrap(input)).get(), StandardCharsets.UTF_8.newDecoder());
             CSVParser csv = CSVParser.builder().setReader(reader).setFormat(FORMAT).get()) {
            Iterator<CSVRecord> records = csv.iterator();
            if (!records.hasNext()) {
                throw new ImportTemplateException(rowNumber, "第 1 行缺少表头");
            }
            List<String> headers = records.next().toList();
            Map<Integer, String> fieldsByColumn = selectColumns.apply(headers);
            List<ImportRow> rows = new ArrayList<>();
            rowNumber++;
            while (records.hasNext()) {
                UploadLimits.checkRow(rowNumber, maxDataRows);
                readRow(records.next(), headers, fieldsByColumn, rowNumber, rows);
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

    public List<String> sourceHeaders(InputStream input) throws IOException {
        try (Reader reader = new InputStreamReader(BOMInputStream.builder().setInputStream(input).get(),
                StandardCharsets.UTF_8.newDecoder());
             CSVParser csv = CSVParser.builder().setReader(reader).setFormat(FORMAT).get()) {
            return csv.iterator().next().toList();
        }
    }

    private static void readRow(CSVRecord record, List<String> headers, Map<Integer, String> fieldsByColumn, int rowNumber, List<ImportRow> rows) {
        Map<String, String> fields = new LinkedHashMap<>();
        boolean hasData = false;
        for (int sourceIndex = 1; sourceIndex <= record.size(); sourceIndex++) {
            String value = record.get(sourceIndex - 1);
            if (ImportRow.isBlank(value)) {
                continue;
            }
            String field = fieldsByColumn.get(sourceIndex);
            if (!fieldsByColumn.containsKey(sourceIndex)) {
                throw new ImportTemplateException(rowNumber, "第 " + sourceIndex + " 列有数据但缺少表头");
            }
            hasData = true;
            ImportRow.putMappedCell(fields, headers.get(sourceIndex - 1), field, value);
        }
        if (hasData) {
            rows.add(new ImportRow(rowNumber, fields));
        }
    }
}
