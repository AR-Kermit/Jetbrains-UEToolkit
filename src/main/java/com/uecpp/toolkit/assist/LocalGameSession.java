package com.uecpp.toolkit.assist;

import com.uecpp.buildprogress.core.JsonLine;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;

/** One ephemeral loopback listener per user-initiated connection. UE never listens on a port. */
public final class LocalGameSession implements GameBackend {
    private final ServerSocket listener;
    private final String key = UUID.randomUUID().toString(), proof = UUID.randomUUID().toString();
    private final long expires = Instant.now().getEpochSecond() + 120;
    private volatile Socket peer;
    private BufferedReader input;
    private Writer output;

    public LocalGameSession() throws IOException {
        listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
    }

    public String bootstrap() throws IOException {
        try (var stream = Objects.requireNonNull(getClass().getResourceAsStream("/assist/game_assist.py"))) {
            String source = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    + "\nstart(" + listener.getLocalPort() + ", '" + key + "', '" + proof + "', " + expires + ")\n";
            // RiderLink clears isolated globals after a call. The callback needs its own module dictionary.
            return "exec(" + quote(source) + ", {})\n";
        }
    }

    public void accept() throws IOException {
        while (!listener.isClosed()) {
            long left = expires * 1000 - System.currentTimeMillis();
            if (left <= 0) throw new SocketTimeoutException("Pairing expired");
            listener.setSoTimeout((int)Math.min(120000, left));
            Socket candidate = listener.accept();
            try {
                candidate.setSoTimeout(2000);
                byte[] expected = ("UEA1 " + key + "\n").getBytes(StandardCharsets.US_ASCII);
                if (!java.security.MessageDigest.isEqual(expected, candidate.getInputStream().readNBytes(expected.length))) {
                    candidate.close();
                    continue;
                }
                peer = candidate;
                if (listener.isClosed()) throw new IOException("Cancelled");
                listener.close();
                candidate.setSoTimeout(15000);
                input = new BufferedReader(new InputStreamReader(candidate.getInputStream(), StandardCharsets.UTF_8));
                output = new OutputStreamWriter(candidate.getOutputStream(), StandardCharsets.UTF_8);
                output.write(proof + "\n");
                output.flush();
                return;
            } catch (IOException failed) {
                candidate.close();
                if (listener.isClosed()) throw failed;
            }
        }
        throw new IOException("Cancelled");
    }

    private static String quote(String value) {
        var result = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"', '\\' -> result.append('\\').append(c);
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (c < 32) result.append(String.format("\\u%04x", (int)c));
                    else result.append(c);
                }
            }
        }
        return result.append('"').toString();
    }

    @Override public Snapshot request(Map<String, String> parameters) throws IOException {
        var query = new StringJoiner(",", "{", "}\n");
        parameters.forEach((key, value) -> query.add(quote(key) + ":" + quote(value)));
        output.write(query.toString());
        output.flush();
        String world = "", name = "", project = "", error = "";
        boolean more = false;
        var actors = new ArrayList<Actor>();
        var components = new ArrayList<Component>();
        var fields = new ArrayList<Field>();
        for (int i = 0; i < 4096; i++) {
            String line = input.readLine();
            if (line == null) throw new EOFException("UE disconnected");
            switch (field(line, "type")) {
                case "world" -> {
                    world = field(line, "id");
                    name = field(line, "name");
                    project = field(line, "project");
                }
                case "actor" -> actors.add(new Actor(field(line, "id"), field(line, "name"), field(line, "cls"),
                        "1".equals(field(line, "player"))));
                case "component" -> components.add(new Component(field(line, "id"), field(line, "name"), field(line, "cls")));
                case "field" -> fields.add(new Field(field(line, "group"), field(line, "key"),
                        field(line, "value"), field(line, "kind")));
                case "more" -> more = true;
                case "idle" -> world = "";
                case "error" -> error = field(line, "message");
                case "end" -> {
                    return new Snapshot(world, name, project, actors, more, components, fields, error);
                }
                default -> throw new IOException("Unknown Game Assist response");
            }
        }
        throw new IOException("Game Assist snapshot too large");
    }

    private static String field(String line, String key) throws IOException {
        String value = JsonLine.field(line, key);
        if (value == null) throw new IOException("Invalid Game Assist response: " + key);
        return value;
    }

    @Override public void close() {
        try { listener.close(); } catch (IOException ignored) {}
        try { if (peer != null) peer.close(); } catch (IOException ignored) {}
    }
}
