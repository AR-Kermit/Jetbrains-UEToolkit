package com.uecpp.buildprogress.core;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Reader for a single line of UnrealBuildTool's {@code Log.json}.
 *
 * <p>The file is JSON Lines: every line is one object such as
 * {@code {"time":"2026-12-02T01:45:22","level":"Warning","message":"...","format":"...","properties":{...}}}
 * written either compactly or with spaces after the colons. Only {@code time}, {@code level} and
 * {@code message} are needed here, so a tolerant scanner is used instead of a JSON parser (the
 * plugin ships no dependencies, and a full parser would still have to be told what to do with
 * partial last lines).</p>
 */
public final class JsonLine {

    private JsonLine() {
    }

    /** The message text of the line, or {@code null} when the line has none. */
    public static String message(String line) {
        return field(line, "message");
    }

    /** The level as written by the tool ({@code Trace}, {@code Debug}, {@code Info}, {@code Warning}, {@code Error}). */
    public static String level(String line) {
        return field(line, "level");
    }

    /** The event time in epoch milliseconds, or {@code -1} when absent or unreadable. */
    public static long timeMillis(String line) {
        return parseTimestamp(field(line, "time"));
    }

    /** Reads a top-level string field; returns {@code null} when it is missing or not a string. */
    public static String field(String line, String name) {
        if (line == null || name == null) {
            return null;
        }
        int length = line.length();
        int index = 0;
        while (index < length) {
            int quote = line.indexOf('"', index);
            if (quote < 0) {
                return null;
            }
            int keyEnd = endOfString(line, quote + 1);
            if (keyEnd < 0) {
                return null;
            }
            int cursor = skipSpace(line, keyEnd + 1);
            if (cursor < length && line.charAt(cursor) == ':') {
                cursor = skipSpace(line, cursor + 1);
                if (cursor < length && line.charAt(cursor) == '"') {
                    int valueEnd = endOfString(line, cursor + 1);
                    if (valueEnd < 0) {
                        return null;
                    }
                    if (unescape(line.substring(quote + 1, keyEnd)).equals(name)) {
                        return unescape(line.substring(cursor + 1, valueEnd));
                    }
                    index = valueEnd + 1;
                    continue;
                }
            }
            index = keyEnd + 1;
        }
        return null;
    }

    /** Parses the timestamp written by the tool; the tool logs in UTC without a zone suffix. */
    public static long parseTimestamp(String value) {
        if (value == null) {
            return -1;
        }
        String text = value.trim();
        if (text.isEmpty()) {
            return -1;
        }
        if (text.endsWith("Z") || text.endsWith("z")) {
            text = text.substring(0, text.length() - 1);
        }
        try {
            return LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private static int skipSpace(String text, int from) {
        int index = from;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }

    private static int endOfString(String text, int from) {
        boolean escaped = false;
        for (int index = from; index < text.length(); index++) {
            char c = text.charAt(index);
            if (escaped) {
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                return index;
            }
        }
        return -1;
    }

    /** Resolves the JSON escapes the tool can emit, including {@code \\uXXXX}. */
    public static String unescape(String text) {
        if (text.indexOf('\\') < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char c = text.charAt(index);
            if (c != '\\' || index + 1 >= text.length()) {
                out.append(c);
                continue;
            }
            char next = text.charAt(++index);
            switch (next) {
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'u' -> {
                    if (index + 4 < text.length()) {
                        String hex = text.substring(index + 1, index + 5);
                        try {
                            out.append((char) Integer.parseInt(hex, 16));
                            index += 4;
                        } catch (NumberFormatException e) {
                            out.append('u');
                        }
                    } else {
                        out.append('u');
                    }
                }
                default -> out.append(next);
            }
        }
        return out.toString();
    }
}
