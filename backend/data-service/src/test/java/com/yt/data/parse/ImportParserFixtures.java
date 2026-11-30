package com.yt.data.parse;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.function.Consumer;

final class ImportParserFixtures {
    static final String PRECISE_HEADCOUNT = "900719925474099312345";
    static final String TEXT_PUBLICATION_NUMBER = "000900719925474099312345";
    static final String OFFSET_OBTAINED_AT = "2026-11-26T09:30:00+05:30";
    private static final Path FIXTURES = Paths.get("..", "..", "tests", "fixtures", "imports");

    private ImportParserFixtures() {
    }

    static InputStream open(String name) throws IOException {
        return Files.newInputStream(FIXTURES.resolve(name));
    }

    static InputStream editValidWorkbook(Consumer<XSSFSheet> edit) throws IOException {
        try (InputStream input = open("valid.xlsx"); XSSFWorkbook workbook = new XSSFWorkbook(input);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            edit.accept(workbook.getSheetAt(0));
            workbook.write(bytes);
            return new ByteArrayInputStream(bytes.toByteArray());
        }
    }

    static InputStream preciseWorkbook() throws IOException {
        return editValidWorkbook(sheet -> {
            sheet.getRow(1).getCell(3).setCellValue(OFFSET_OBTAINED_AT);
            sheet.getRow(1).getCell(6).setCellValue(TEXT_PUBLICATION_NUMBER);
            sheet.getRow(1).getCell(13).setCellValue(PRECISE_HEADCOUNT);
            XSSFCell publishedOn = sheet.getRow(1).getCell(7);
            publishedOn.setCellValue(LocalDate.of(2026, 11, 25));
            CellStyle dateStyle = sheet.getWorkbook().createCellStyle();
            dateStyle.setDataFormat(sheet.getWorkbook().createDataFormat().getFormat("dd/mm/yyyy"));
            publishedOn.setCellStyle(dateStyle);
        });
    }
}
