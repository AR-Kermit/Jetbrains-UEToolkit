package com.uecpp.buildprogress.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Follows a log file that a compiler driver appends to while it runs.
 *
 * <p>File identity and length changes mark a new stream. The caller checks whether
 * that stream actually contains a build.</p>
 *
 * <p>Plain Java on purpose: it is replayed by the offline tests without an IDE.</p>
 */
public final class UbtLogTailer {
    /** Upper bound for a single read, so a huge log cannot stall the caller. */
    private static final int MAX_CHUNK = 4 * 1024 * 1024;

    private final Path path;

    private long offset;
    private Object fileKey;
    private boolean known;
    private boolean discardPartial;
    private byte[] carry = new byte[0];
    private boolean replaced;
    private IOException lastError;

    public UbtLogTailer(Path path) {
        this.path = Objects.requireNonNull(path, "path");
    }

    public Path getPath() {
        return path;
    }

    /** Why the last read failed, or {@code null}. Resets as soon as a read succeeds again. */
    public IOException getLastError() {
        return lastError;
    }

    /**
     * Forgets whatever the file already contains: only text appended afterwards is reported. The
     * creation of a new file after this call still counts as a replacement.
     */
    public void skipToEnd() {
        discardPartial = false;
        replaced = false;
        carry = new byte[0];
        BasicFileAttributes attrs = readAttributes();
        if (attrs == null) {
            known = false;
            fileKey = null;
            offset = 0;
            return;
        }
        known = true;
        fileKey = attrs.fileKey();
        offset = attrs.size();
    }

    /** True when the last {@link #poll()} saw a freshly created or truncated file. */
    public boolean wasReplaced() {
        return replaced;
    }

    public boolean isPresent() {
        return known;
    }

    /** Start at a recent complete line when opening an existing large runtime log. */
    public void startNearEnd(int bytes) {
        skipToEnd();
        if (offset <= bytes) {
            offset = 0;
        } else {
            offset -= bytes;
            discardPartial = true;
        }
    }

    /**
     * Reads the text appended since the previous call.
     *
     * @return complete lines, never {@code null}; empty when nothing new arrived
     */
    public List<String> poll() {
        replaced = false;
        BasicFileAttributes attrs = readAttributes();
        if (attrs == null) {
            if (lastError != null) return Collections.emptyList();
            // The tool rotated the log away; the next file creation is a new build.
            known = false;
            fileKey = null;
            offset = 0;
            carry = new byte[0];
            return Collections.emptyList();
        }

        Object key = attrs.fileKey();
        if (!known) {
            startFromBeginning(key);
        } else if (!sameKey(fileKey, key) || attrs.size() < offset) {
            startFromBeginning(key);
        }

        long size = attrs.size();
        if (size <= offset) {
            return Collections.emptyList();
        }
        int wanted = (int) Math.min(size - offset, MAX_CHUNK);
        byte[] chunk = new byte[wanted];
        int read = readAt(chunk);
        if (read <= 0) {
            return Collections.emptyList();
        }
        offset += read;

        byte[] all;
        if (carry.length == 0) {
            all = read == wanted ? chunk : java.util.Arrays.copyOf(chunk, read);
        } else {
            all = new byte[carry.length + read];
            System.arraycopy(carry, 0, all, 0, carry.length);
            System.arraycopy(chunk, 0, all, carry.length, read);
        }
        int lastBreak = startOfNextLine(all);
        if (lastBreak < 0) {
            if (all.length > MAX_CHUNK || discardPartial) {
                discardPartial = true;
                carry = new byte[0];
            } else {
                carry = all;
            }
            return Collections.emptyList();
        }
        carry = new byte[all.length - lastBreak];
        System.arraycopy(all, lastBreak, carry, 0, carry.length);

        int start = 0;
        if (discardPartial) {
            while (start < lastBreak && all[start++] != '\n') { }
            discardPartial = false;
        }
        String text = new String(all, start, lastBreak - start, StandardCharsets.UTF_8);
        List<String> lines = new ArrayList<>();
        for (String raw : text.split("\n", -1)) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (!line.isEmpty()) {
                lines.add(line);
            }
        }
        return lines;
    }

    private void startFromBeginning(Object key) {
        discardPartial = false;
        known = true;
        fileKey = key;
        offset = 0;
        carry = new byte[0];
        replaced = true;
    }

    private int readAt(byte[] target) {
        try (SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.READ)) {
            channel.position(offset);
            ByteBuffer buffer = ByteBuffer.wrap(target);
            while (buffer.hasRemaining()) {
                int n = channel.read(buffer);
                if (n <= 0) {
                    break;
                }
            }
            lastError = null;
            return buffer.position();
        } catch (IOException e) {
            lastError = e;
            return -1;
        }
    }

    private BasicFileAttributes readAttributes() {
        try {
            BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
            lastError = null;
            return attrs;
        } catch (java.nio.file.NoSuchFileException missing) {
            lastError = null;
            return null;
        } catch (IOException e) {
            lastError = e;
            return null;
        }
    }

    private static boolean sameKey(Object left, Object right) {
        return left == null ? right == null : left.equals(right);
    }

    /** Byte index just after the last line break, or -1 when the buffer holds no complete line. */
    private static int startOfNextLine(byte[] data) {
        for (int i = data.length - 1; i >= 0; i--) {
            if (data[i] == '\n') {
                return i + 1;
            }
        }
        return -1;
    }
}
