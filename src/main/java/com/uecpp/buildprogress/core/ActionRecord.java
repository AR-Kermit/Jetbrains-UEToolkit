package com.uecpp.buildprogress.core;

/** One finished (or currently reported) Unreal Build Tool action such as {@code [12/66] Compile [x64] Module.Foo.3.cpp}. */
public final class ActionRecord {
    public enum Category { COMPILE, LINK, OTHER }
    public final Category category;
    public final LogEntry.Level level;
    public final int index;
    public final int total;
    /** {@code Compile}, {@code Link}, {@code WriteMetadata}, ... */
    public final String kind;
    /** {@code x64} for {@code Compile [x64] ...}, empty when the line has no tag. */
    public final String tag;
    /** {@code Module.Foo.3.cpp} / {@code UnrealEditor-Foo.dll}. */
    public final String target;
    /** The line without the {@code [i/N]} prefix. */
    public final String raw;
    public final long atMillis;
    /** Time since the previous action, -1 when unknown. */
    public final long deltaMillis;

    ActionRecord(int index, int total, String kind, String tag, String target, String raw, long atMillis, long deltaMillis, LogEntry.Level level) {
        this.level = level;
        String lower = kind.toLowerCase(java.util.Locale.ROOT);
        category = lower.startsWith("compile") ? Category.COMPILE
                : lower.startsWith("link") ? Category.LINK : Category.OTHER;
        this.index = index;
        this.total = total;
        this.kind = kind;
        this.tag = tag;
        this.target = target;
        this.raw = raw;
        this.atMillis = atMillis;
        this.deltaMillis = deltaMillis;
    }

}
