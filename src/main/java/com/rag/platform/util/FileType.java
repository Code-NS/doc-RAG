package com.rag.platform.util;

import org.apache.tika.Tika;

public enum FileType {
    PDF,
    DOCX,
    UNSUPPORTED;

    private static final Tika TIKA = new Tika();

    public static FileType detect(byte[] data, String filename, String contentType) {
        try {
            String detected = TIKA.detect(data, filename);
            if (detected == null && contentType != null) detected = contentType;
            if (detected == null) return UNSUPPORTED;
            detected = detected.toLowerCase();
            if (detected.contains("pdf")) return PDF;
            if (detected.contains("officedocument.wordprocessingml") || detected.contains("docx") || detected.contains("msword"))
                return DOCX;
        } catch (Exception ignored) { }
        if (filename != null) {
            String lower = filename.toLowerCase();
            if (lower.endsWith(".pdf")) return PDF;
            if (lower.endsWith(".docx") || lower.endsWith(".doc")) return DOCX;
        }
        return UNSUPPORTED;
    }
}
