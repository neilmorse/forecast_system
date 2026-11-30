package com.yt.data.parse;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

// Implements: [REQ-02] [AC-02] [AC-18]
public final class ImportRow {
    private final int rowNumber;
    private final Map<String, String> fields;

    public ImportRow(int rowNumber, Map<String, String> fields) {
        this.rowNumber = rowNumber;
        this.fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public int getRowNumber() {
        return rowNumber;
    }

    public Map<String, String> getFields() {
        return fields;
    }
}
