package com.uecpp.buildprogress.core;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A compiler or UnrealBuildTool diagnostic line, de-duplicated by identity. */
public final class Diagnostic {
    public enum Severity { ERROR, WARNING }

    public final Severity severity;
    public final String file;
    public final int line;
    public final String code;
    public final String message;
    public final long atMillis;
    public final boolean ignored;
    private final String ignoreId;
    int occurrences = 1;

    Diagnostic(Severity severity, String file, int line, String code, String message, long atMillis, boolean ignored) {
        this.severity = severity;
        this.file = file == null ? "" : file;
        this.line = line;
        this.code = code == null ? "" : code;
        this.message = message == null ? "" : message;
        this.atMillis = atMillis;
        this.ignored = ignored;
        // Compute once during parsing so changing a rule never hashes the entire table on the EDT.
        String identity = severity + "\0" + this.file + "\0" + line + "\0" + this.code + "\0" + this.message;
        ignoreId = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
    }

    /** The full identity stays stable regardless of display formatting or occurrence count. */
    public String ignoreId() {
        return ignoreId;
    }

    public String ignoreLabel() {
        return severity + "  " + location() + "  " + code + "  " + message;
    }

    Diagnostic withIgnored(boolean value) {
        if (ignored == value) return this;
        Diagnostic copy = new Diagnostic(severity, file, line, code, message, atMillis, value);
        copy.occurrences = occurrences;
        return copy;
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
