package com.yt.data.parse;

// Implements: [REQ-02] [AC-18]
public final class ImportTemplateException extends RuntimeException {
    private final int rowNumber;

    public ImportTemplateException(int rowNumber, String message) {
        this(rowNumber, message, null);
    }

    public ImportTemplateException(int rowNumber, String message, Throwable cause) {
        super(message, cause);
        this.rowNumber = rowNumber;
    }

    public int getRowNumber() {
        return rowNumber;
    }
}
