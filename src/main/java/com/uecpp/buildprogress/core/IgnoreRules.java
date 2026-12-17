package com.uecpp.buildprogress.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Immutable project rules. Exact overrides take precedence over broad text and regex matches. */
public final class IgnoreRules {
    public enum Scope { BUILD, RUNTIME, BOTH }
    public enum Kind { TEXT, REGEX, EXACT, ALLOW }

    public record Rule(Scope scope, Kind kind, String id, String text) {
        public boolean exact() { return kind == Kind.EXACT || kind == Kind.ALLOW; }

        public String encode() { return scope + ":" + kind + ":" + id + ":" + text; }

        public static Rule decode(String saved) {
            String[] parts = saved.split(":", 4);
            // Older versions stored only the UUID of a build diagnostic.
            if (parts.length == 1) return new Rule(Scope.BUILD, Kind.EXACT, saved, saved);
            if (parts.length != 4 || parts[3].isBlank()) throw new IllegalArgumentException("Invalid ignore rule");
            return new Rule(Scope.valueOf(parts[0]), Kind.valueOf(parts[1]), parts[2], parts[3]);
        }

        public Pattern compile() {
            return Pattern.compile(text, kind == Kind.REGEX ? 0
                    : Pattern.LITERAL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        }
    }

    // User regexes also run during a live table refresh. Bound backtracking on long log lines.
    private static final class RegexInput implements CharSequence {
        private final String text;
        private long remaining;

        RegexInput(String text) {
            this.text = text;
            remaining = 32_768 + 128L * text.length();
        }

        @Override public int length() { return text.length(); }
        @Override public char charAt(int index) {
            if (--remaining < 0) throw new MatchLimit();
            return text.charAt(index);
        }
        @Override public CharSequence subSequence(int start, int end) { return text.subSequence(start, end); }
        @Override public String toString() { return text; }
    }

    private static final class MatchLimit extends RuntimeException {}

    private static boolean matches(Pattern pattern, String text) {
        if ((pattern.flags() & Pattern.LITERAL) != 0) return pattern.matcher(text).find();
        try {
            return pattern.matcher(new RegexInput(text)).find();
        } catch (MatchLimit | StackOverflowError e) {
            // Keep the diagnostic visible if the regex engine cannot finish safely.
            return false;
        }
    }

    public static final IgnoreRules EMPTY = new IgnoreRules(List.of());
    private final List<Rule> entries;
    private final Map<String, Boolean> overrides = new HashMap<>();
    private final List<Pattern> build = new ArrayList<>(), runtime = new ArrayList<>();

    public IgnoreRules(List<Rule> rules) {
        entries = List.copyOf(rules);
        for (Rule rule : entries) {
            if (rule.exact()) {
                overrides.put(rule.id, rule.kind == Kind.EXACT);
            } else {
                Pattern pattern = rule.compile();
                if (rule.scope != Scope.RUNTIME) build.add(pattern);
                if (rule.scope != Scope.BUILD) runtime.add(pattern);
            }
        }
    }

    public List<Rule> entries() { return entries; }

    public boolean ignores(Diagnostic item) {
        Boolean exact = overrides.get(item.ignoreId());
        if (exact != null) return exact;
        return matchesBuild(item);
    }

    public boolean matchesBuild(Diagnostic item) {
        for (Pattern pattern : build) {
            if (matches(pattern, item.message) || matches(pattern, item.code) || matches(pattern, item.file)) return true;
        }
        return false;
    }

    public boolean ignoresRuntime(String id, String category, String message) {
        Boolean exact = overrides.get(id);
        if (exact != null) return exact;
        return matchesRuntime(category, message);
    }

    public boolean matchesRuntime(String category, String message) {
        for (Pattern pattern : runtime) {
            if (matches(pattern, message) || matches(pattern, category)) return true;
        }
        return false;
    }

    public IgnoreRules withOverride(Scope scope, String id, String label, boolean ignore, boolean matchedByPattern) {
        var next = new ArrayList<>(entries);
        next.removeIf(rule -> rule.exact() && rule.id.equals(id));
        if (ignore != matchedByPattern) {
            // Persist a short preview for the editor. The ID still covers the entire original message.
            String preview = label.lines().findFirst().orElse(id);
            if (preview.length() > 250) preview = preview.substring(0, 250) + "…";
            next.add(new Rule(scope, ignore ? Kind.EXACT : Kind.ALLOW, id, preview));
        }
        return new IgnoreRules(next);
    }
}
