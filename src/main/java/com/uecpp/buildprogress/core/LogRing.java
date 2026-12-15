package com.uecpp.buildprogress.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Bounded buffer of the newest log lines.
 *
 * <p>A full Unreal build writes hundreds of thousands of lines; the page only ever shows a
 * window of the newest ones, so the ring keeps a fixed amount and drops the oldest.</p>
 */
public final class LogRing {

    public static final int DEFAULT_CAPACITY = 20000;

    private final int capacity;
    private final ArrayDeque<LogEntry> items;

    public LogRing() {
        this(DEFAULT_CAPACITY);
    }

    public LogRing(int capacity) {
        this.capacity = Math.max(1, capacity);
        this.items = new ArrayDeque<>(Math.min(this.capacity, 4096));
    }

    public synchronized void add(LogEntry entry) {
        if (entry == null) {
            return;
        }
        items.addLast(entry);
        while (items.size() > capacity) {
            items.removeFirst();
        }
    }

    /** Oldest first. */
    public synchronized List<LogEntry> entries() {
        return new ArrayList<>(items);
    }

    public synchronized int size() {
        return items.size();
    }

    public synchronized int capacity() {
        return capacity;
    }

    public synchronized long count(LogEntry.Level level) {
        long total = 0;
        for (LogEntry entry : items) {
            if (entry.level == level) {
                total++;
            }
        }
        return total;
    }

    public synchronized void clear() {
        items.clear();
    }
}
