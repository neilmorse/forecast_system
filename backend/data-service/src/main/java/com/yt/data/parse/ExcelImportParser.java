package com.yt.data.parse;

import com.yt.data.service.ColumnSelection;

import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Component
public final class ExcelImportParser {
    // Implements: [REQ-02] [AC-02] [AC-18]
    public List<ImportRow> parse(InputStream input) throws IOException {
        return parse(input, Integer.MAX_VALUE);
    }

    public List<ImportRow> parse(InputStream input, int maxDataRows) throws IOException {
        return read(input, maxDataRows, null, ImportTemplate::fieldsByColumn);
    }

    // Implements: [REQ-02] [AC-27]. Supply column selections for the source headers in file order.
    public List<ImportRow> parse(InputStream input, int maxDataRows,
                                 Function<List<String>, Map<Integer, String>> selectColumns) throws IOException {
        return read(input, maxDataRows, null, headers -> ImportTemplate.selectedFields(headers, selectColumns.apply(headers)));
    }

    // Implements: [REQ-02] [AC-27]. Read using the identity basis supplied for each source position.
    public List<ImportRow> parse(InputStream input, int maxDataRows, List<ColumnSelection> choices) throws IOException {
        return read(input, maxDataRows, null, headers -> ColumnSelection.importFields(headers, choices));
    }

    public List<ImportRow> parseMapping(InputStream input, int maxDataRows, Integer sheetIndex,
                                        Function<List<String>, Map<Integer, String>> selectColumns) throws IOException {
        return read(input, maxDataRows, sheetIndex, headers -> ImportTemplate.selectedFields(headers, selectColumns.apply(headers)));
    }

    public List<ImportRow> parseSelected(InputStream input, int maxDataRows, int sheetIndex, List<ColumnSelection> choices) throws IOException {
        return read(input, maxDataRows, sheetIndex, headers -> ColumnSelection.importFields(headers, choices));
    }

    public static final class SelectionRequired extends RuntimeException {
        public final List<String> worksheets;

        SelectionRequired(XSSFWorkbook workbook) {
            worksheets = new ArrayList<>();
            for (int i = 0; i < workbook.getNumberOfSheets(); i++) worksheets.add(workbook.getSheetName(i));
        }
    }

    private List<ImportRow> read(InputStream input, int maxDataRows, Integer sheetIndex,
                                 Function<List<String>, Map<Integer, String>> selectColumns) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(input, false)) {
            int count = workbook.getNumberOfSheets();
            if (count == 0) throw new ImportTemplateException(1, "Excel 工作簿缺少工作表");
            if (count > 1 && sheetIndex == null) throw new SelectionRequired(workbook);
            int index = sheetIndex == null ? 0 : sheetIndex;
            if (index < 0 || index >= count) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "选定的工作表不存在");
            XSSFSheet sheet = workbook.getSheetAt(index);
            List<String> headers = readHeader(sheet.getRow(0));
            Map<Integer, String> fieldsByColumn = selectColumns.apply(headers);
            List<ImportRow> rows = new ArrayList<>();
            for (Row row : sheet) {
                if (row.getRowNum() == 0) {
                    continue;
                }
                UploadLimits.checkRow(row.getRowNum() + 1, maxDataRows);
                readRow(row, headers, fieldsByColumn, rows);
            }
            return rows;
        } catch (POIXMLException malformed) {
            throw new ImportTemplateException(1, "Excel 工作簿结构无效", malformed);
        }
    }

    public List<String> sourceHeaders(InputStream input, int sheetIndex) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(input, false)) {
            return readHeader(workbook.getSheetAt(sheetIndex).getRow(0));
        }
    }

    private static List<String> readHeader(Row row) {
        if (row == null) {
            throw new ImportTemplateException(1, "第 1 行缺少表头");
        }
        List<String> headers = new ArrayList<>();
        for (int column = 0; column < row.getLastCellNum(); column++) {
            Cell cell = row.getCell(column, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
            if (cell != null && cell.getCellType() != CellType.STRING) {
                throw new ImportTemplateException(1, "表头第 " + (column + 1) + " 列须为文本");
            }
            headers.add(cell == null ? null : cell.getStringCellValue());
        }
        return headers;
    }

    private static void readRow(Row row, List<String> headers, Map<Integer, String> fieldsByColumn, List<ImportRow> rows) {
        Map<String, String> fields = new LinkedHashMap<>();
        boolean hasData = false;
        for (Cell cell : row) {
            int sourceIndex = cell.getColumnIndex() + 1;
            String field = fieldsByColumn.get(sourceIndex);
            String value = readCell((XSSFCell) cell, field);
            if (ImportRow.isBlank(value)) {
                continue;
            }
            if (!fieldsByColumn.containsKey(sourceIndex)) {
                throw new ImportTemplateException(row.getRowNum() + 1,
                        "第 " + sourceIndex + " 列有数据但缺少表头");
            }
            hasData = true;
            ImportRow.putMappedCell(fields, headers.get(sourceIndex - 1), field, value);
        }
        if (hasData) {
            rows.add(new ImportRow(row.getRowNum() + 1, fields));
        }
    }

    // Implements: [REQ-02] [AC-02]. Formula and hyperlink targets are never resolved.
    private static String readCell(XSSFCell cell, String field) {
        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case FORMULA:
                String formula = cell.getCellFormula();
                if (formula == null || formula.trim().isEmpty()) {
                    throw new ImportTemplateException(cell.getRowIndex() + 1, "Excel 公式缺少静态表达式");
                }
                return "=" + formula;
            case NUMERIC:
                if (ImportTemplate.PUBLISHED_ON.equals(field) && DateUtil.isCellDateFormatted(cell)) {
                    return cell.getLocalDateTimeCellValue().toLocalDate().toString();
                }
                BigDecimal number = new BigDecimal(cell.getRawValue()).stripTrailingZeros();
                // Avoid expanding a scale outside the range of Excel numeric cells.
                return number.scale() >= -308 && number.scale() <= 325 ? number.toPlainString() : number.toString();
            case BOOLEAN:
                return Boolean.toString(cell.getBooleanCellValue());
            case ERROR:
                return FormulaError.forInt(cell.getErrorCellValue()).getString();
            case BLANK:
                return "";
            default:
                throw new ImportTemplateException(cell.getRowIndex() + 1, "Excel 单元格类型无效");
        }
    }
}
