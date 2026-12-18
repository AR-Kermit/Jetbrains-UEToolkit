package com.uecpp.toolkit.assist;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** No IDE or transport dependencies. A native UE provider can supply the same snapshots. */
public interface GameBackend extends AutoCloseable {
    record Actor(String id, String name, String type, boolean player) {
        public String bookmark() {
            return id.substring(id.indexOf(':') + 1).replaceAll("UEDPIE_\\d+_", "");
        }
        @Override public String toString() { return name; }
    }
    record Component(String id, String name, String type) {
        @Override public String toString() { return type.isEmpty() ? name : name + " · " + type; }
    }
    record Field(String group, String key, String value, String kind) {
        public boolean editable() { return !kind.isBlank(); }
    }
    record Snapshot(String world, String name, String project, List<Actor> actors, boolean more,
                    List<Component> components, List<Field> fields, String error) {}

    /** Blocking calls are serialized by the panel's worker. close() must unblock pending I/O. */
    Snapshot request(Map<String, String> parameters) throws IOException;
    @Override void close();
}
