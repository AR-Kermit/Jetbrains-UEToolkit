package com.uecpp.buildprogress.core;

/** A compiler or UnrealBuildTool diagnostic line, de-duplicated by identity. */
public final class Diagnostic {
    public enum Severity { ERROR, WARNING }

    public final Severity severity;
    public final String file;
    public final int line;
    public final String code;
    public final String message;
    public final long atMillis;
    int occurrences = 1;

    Diagnostic(Severity severity, String file, int line, String code, String message, long atMillis) {
        this.severity = severity;
        this.file = file == null ? "" : file;
        this.line = line;
        this.code = code == null ? "" : code;
        this.message = message == null ? "" : message;
        this.atMillis = atMillis;
    }

    public int getOccurrences() {
        return occurrences;
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }

    public String shortFile() {
        String f = file.replace('\\', '/');
        int slash = f.lastIndexOf('/');
        return slash >= 0 ? f.substring(slash + 1) : f;
    }

    public String location() {
        if (line <= 0) {
            return shortFile();
        }
        return shortFile() + ":" + line;
    }

    public String label() {
        StringBuilder sb = new StringBuilder();
        sb.append(location());
        if (!code.isEmpty()) {
            sb.append("  ").append(code);
        }
        if (!message.isEmpty()) {
            sb.append("  ").append(message);
        }
        if (occurrences > 1) {
            sb.append("  (x").append(occurrences).append(')');
        }
        return sb.toString();
    }
}
