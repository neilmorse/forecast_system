package com.yt.data.parse;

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

@Component
public final class ExcelImportParser {
    // Implements: [REQ-02] [AC-02] [AC-18]
    public List<ImportRow> parse(InputStream input) throws IOException {
        return parse(input, Integer.MAX_VALUE);
    }

    public List<ImportRow> parse(InputStream input, int maxDataRows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(input, false)) {
            if (workbook.getNumberOfSheets() != 1) {
                throw new ImportTemplateException(1, "Excel 模板须包含一个招聘发布工作表");
            }
            XSSFSheet sheet = workbook.getSheetAt(0);
            Map<Integer, String> fieldsByColumn = readHeader(sheet.getRow(0));
            List<ImportRow> rows = new ArrayList<>();
            for (Row row : sheet) {
                if (row.getRowNum() == 0) {
                    continue;
                }
                UploadLimits.checkRow(row.getRowNum() + 1, maxDataRows);
                Map<String, String> fields = readFields(row, fieldsByColumn);
                if (!fields.isEmpty()) {
                    rows.add(new ImportRow(row.getRowNum() + 1, fields));
                }
            }
            return rows;
        }
    }

    private static Map<Integer, String> readHeader(Row row) {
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
        return ImportTemplate.fieldsByColumn(headers);
    }

    private static Map<String, String> readFields(Row row, Map<Integer, String> fieldsByColumn) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (Cell cell : row) {
            String field = fieldsByColumn.get(cell.getColumnIndex());
            String value = readCell((XSSFCell) cell, field);
            if (value.trim().isEmpty()) {
                continue;
            }
            if (field == null) {
                throw new ImportTemplateException(row.getRowNum() + 1,
                        "第 " + (cell.getColumnIndex() + 1) + " 列有数据但缺少表头");
            }
            fields.put(field, value);
        }
        return fields;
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
