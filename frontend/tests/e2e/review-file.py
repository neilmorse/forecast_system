"""Encode the shared synthetic review rows as UTF-8 CSV or text cells in an XLSX workbook."""
import csv
import io
import json
import sys
import xml.etree.ElementTree as ET
from zipfile import ZipFile, ZIP_DEFLATED

rows = list(csv.reader(sys.stdin)) if sys.argv[3:] == ["--from-csv"] else json.load(sys.stdin)
if sys.argv[1] == "csv":
    output = io.StringIO(newline="")
    csv.writer(output).writerows(rows)
    sys.stdout.buffer.write(output.getvalue().encode("utf-8"))
else:
    sheet = ET.Element("worksheet", xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main")
    data = ET.SubElement(sheet, "sheetData")
    for number, values in enumerate(rows, 1):
        row = ET.SubElement(data, "row", r=str(number))
        for index, value in enumerate(values):
            cell = ET.SubElement(row, "c", r=f"{chr(65 + index)}{number}", t="inlineStr")
            ET.SubElement(ET.SubElement(cell, "is"), "t").text = value
    output = io.BytesIO()
    with ZipFile(sys.argv[2]) as template, ZipFile(output, "w", ZIP_DEFLATED) as workbook:
        for path in template.namelist():
            workbook.writestr(path, ET.tostring(sheet, encoding="utf-8") if path == "xl/worksheets/sheet1.xml"
                              else template.read(path))
    sys.stdout.buffer.write(output.getvalue())
