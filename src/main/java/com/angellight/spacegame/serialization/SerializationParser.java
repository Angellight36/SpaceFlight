package com.angellight.spacegame.serialization;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Parses SerializationBuffer's line-oriented braces into a recursive generic tree. */
public final class SerializationParser {
    private final String[] lines;
    private int index;

    private SerializationParser(String input) {
        // Match the writer's line delimiters without splitting Unicode separators inside quoted strings.
        lines = Objects.requireNonNull(input, "input").split("\\r\\n|\\n|\\r", -1);
    }

    /** Indentation is ignored; braces, field names and scalar lines define structure. */
    public static DataNode parse(String input) {
        return new SerializationParser(input).section("root", false);
    }

    private DataNode section(String path, boolean nested) {
        Map<String, DataNode> children = new LinkedHashMap<>();
        while (index < lines.length) {
            String line = lines[index++].trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.equals("}")) {
                if (!nested) {
                    throw problem("unexpected closing brace");
                }
                return new DataNode(null, children, path);
            }
            int colon = line.indexOf(':');
            int brace = line.indexOf('{');
            boolean isSection = brace >= 0 && (colon < 0 || brace < colon);
            int delimiter;
            if (isSection) {
                delimiter = brace;
            } else {
                delimiter = colon;
            }
            if (delimiter < 1) {
                throw problem("expected name followed by ':' or '{'");
            }
            String name = line.substring(0, delimiter).trim();
            if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                throw problem("invalid field name: " + name);
            }
            if (children.containsKey(name)) {
                throw problem("duplicate field: " + path + "." + name);
            }
            DataNode child;
            if (isSection) {
                if (!line.substring(brace + 1).trim().isEmpty()) {
                    throw problem("unexpected text after opening brace");
                }
                child = section(path + "." + name, true);
            } else {
                String scalar = line.substring(colon + 1).trim();
                if (scalar.isEmpty()) {
                    throw problem("empty scalar for " + name);
                }
                child = new DataNode(scalar, null, path + "." + name);
            }
            children.put(name, child);
        }
        if (nested) {
            throw problem("unclosed section " + path);
        }
        return new DataNode(null, children, path);
    }

    private IllegalArgumentException problem(String message) {
        return new IllegalArgumentException("Line " + index + ": " + message);
    }
}
