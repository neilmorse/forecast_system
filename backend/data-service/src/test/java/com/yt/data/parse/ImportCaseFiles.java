package com.yt.data.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Implements: [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26]
public final class ImportCaseFiles {
    private static final ObjectMapper JSON = new ObjectMapper();

    private ImportCaseFiles() {
    }

    public enum Format {
        XLSX, CSV
    }

    public static JsonNode load() throws IOException {
        return read("review-cases.json");
    }

    public static Map<String, String> rowFields(JsonNode fixture, String rowName) {
        Map<String, String> fields = new LinkedHashMap<>();
        putFields(fields, fixture.required("defaults"));
        putFields(fields, fixture.required("rows").required(rowName));
        return fields;
    }

    // Generate each file once so repeated uploads of a file use the original bytes in either format.
    public static Map<String, byte[]> generate(JsonNode fixture, String caseName, Format format) throws IOException {
        List<String> headers = new ArrayList<>();
        read("baseline.json").required("headers").forEach(header -> headers.add(header.textValue()));
        Map<Integer, String> columns = ImportTemplate.fieldsByColumn(headers);
        JsonNode files = fixture.required("cases").required(caseName).required("files");
        Map<String, byte[]> generated = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> entries = files.fields();
        while (entries.hasNext()) {
            Map.Entry<String, JsonNode> file = entries.next();
            List<List<String>> rows = new ArrayList<>();
            rows.add(headers);
            for (JsonNode rowName : file.getValue()) {
                Map<String, String> fields = rowFields(fixture, rowName.textValue());
                if (!columns.values().containsAll(fields.keySet())) {
                    throw new IllegalArgumentException("导入样本含未知字段 " + rowName.textValue());
                }
                List<String> row = new ArrayList<>();
                columns.values().forEach(field -> row.add(fields.getOrDefault(field, "")));
                rows.add(row);
            }
            generated.put(file.getKey(), format == Format.XLSX ? excel(rows) : csv(rows));
        }
        return generated;
    }

    private static JsonNode read(String fileName) throws IOException {
        try (InputStream input = ImportParserFixtures.open(fileName)) {
            return JSON.readTree(input);
        }
    }

    private static void putFields(Map<String, String> result, JsonNode fields) {
        fields.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isTextual()) {
                throw new IllegalArgumentException("导入样本字段须为文本 " + entry.getKey());
            }
            result.put(entry.getKey(), entry.getValue().textValue());
        });
    }

    private static byte[] excel(List<List<String>> rows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("招聘发布");
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                Row excelRow = sheet.createRow(rowIndex);
                List<String> values = rows.get(rowIndex);
                for (int column = 0; column < values.size(); column++) {
                    excelRow.createCell(column).setCellValue(values.get(column));
                }
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static byte[] csv(List<List<String>> rows) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (CSVPrinter printer = new CSVPrinter(new OutputStreamWriter(output, StandardCharsets.UTF_8), CSVFormat.DEFAULT)) {
            for (List<String> values : rows) {
                printer.printRecord(values);
            }
        }
        return output.toByteArray();
    }
}
