package com.angellight.spacegame.serialization;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Parses SerializationBuffer's line-oriented braces into a recursive generic tree. */
public final class SerializationParser {
    private final String input;
    private int offset;
    private int lineNumber;
    private int lineStart;
    private int lineEnd;
    private boolean hasMoreLines = true;

    private SerializationParser(String input) {
        this.input = Objects.requireNonNull(input, "input");
    }

    /** Indentation is ignored; braces, field names and scalar lines define structure. */
    public static DataNode parse(String input) {
        return parse(input, Integer.MAX_VALUE);
    }

    /** Parses a document with a maximum number of nested named sections. */
    public static DataNode parse(String input, int maxSectionDepth) {
        if (maxSectionDepth < 0) {
            throw new IllegalArgumentException("Maximum section depth must be nonnegative");
        }
        return new SerializationParser(input).section("root", 0, maxSectionDepth);
    }

    /** Parses one named section recursively; nesting comes from braces, never indentation. */
    private DataNode section(String path, int depth, int maxSectionDepth) {
        Map<String, DataNode> children = new LinkedHashMap<>();
        while (hasMoreLines) {
            readLine();
            int start = trimStart(lineStart, lineEnd);
            int end = trimEnd(start, lineEnd);
            if (start == end) {
                continue;
            }
            if (end - start == 1 && input.charAt(start) == '}') {
                if (depth == 0) {
                    throw problem("unexpected closing brace");
                }
                return new DataNode(null, children, path);
            }
            int colon = -1;
            int brace = -1;
            for (int index = start; index < end; index++) {
                char character = input.charAt(index);
                if (character == ':' && colon < 0) {
                    colon = index;
                } else if (character == '{' && brace < 0) {
                    brace = index;
                }
            }
            boolean isSection = brace >= 0 && (colon < 0 || brace < colon);
            int delimiter = isSection ? brace : colon;
            if (delimiter - start < 1) {
                throw problem("expected name followed by ':' or '{'");
            }
            int nameStart = trimStart(start, delimiter);
            int nameEnd = trimEnd(nameStart, delimiter);
            if (!isValidName(nameStart, nameEnd)) {
                throw problem("invalid field name: " + input.substring(nameStart, nameEnd));
            }
            String name = input.substring(nameStart, nameEnd);
            if (children.containsKey(name)) {
                throw problem("duplicate field: " + path + "." + name);
            }
            DataNode child;
            if (isSection) {
                int trailingStart = trimStart(brace + 1, lineEnd);
                if (trailingStart != trimEnd(trailingStart, lineEnd)) {
                    throw problem("unexpected text after opening brace");
                }
                if (depth == maxSectionDepth) {
                    throw problem("section nesting exceeds " + maxSectionDepth);
                }
                child = section(path + "." + name, depth + 1, maxSectionDepth);
            } else {
                int scalarStart = trimStart(colon + 1, lineEnd);
                int scalarEnd = trimEnd(scalarStart, lineEnd);
                if (scalarStart == scalarEnd) {
                    throw problem("empty scalar for " + name);
                }
                child = new DataNode(input.substring(scalarStart, scalarEnd), null, path + "." + name);
            }
            children.put(name, child);
        }
        if (depth > 0) {
            throw problem("unclosed section " + path);
        }
        return new DataNode(null, children, path);
    }

    /** Advances to the next CR, LF, or CRLF-delimited line without materializing a line string. */
    private void readLine() {
        lineStart = offset;
        int end = offset;
        while (end < input.length() && input.charAt(end) != '\r' && input.charAt(end) != '\n') {
            end++;
        }
        lineEnd = end;
        if (end == input.length()) {
            offset = end + 1;
            hasMoreLines = false;
        } else {
            char separator = input.charAt(end++);
            if (separator == '\r' && end < input.length() && input.charAt(end) == '\n') {
                end++;
            }
            offset = end;
        }
        lineNumber++;
    }

    /** Applies String.trim's historical U+0020-and-below whitespace rule to a source range. */
    private int trimStart(int start, int end) {
        while (start < end && input.charAt(start) <= ' ') {
            start++;
        }
        return start;
    }

    /** Applies String.trim's historical U+0020-and-below whitespace rule to a source range. */
    private int trimEnd(int start, int end) {
        while (start < end && input.charAt(end - 1) <= ' ') {
            end--;
        }
        return end;
    }

    /** Matches the serialization format's ASCII field-name expression without compiling a regex. */
    private boolean isValidName(int start, int end) {
        if (start >= end || !isNameStart(input.charAt(start))) {
            return false;
        }
        for (int index = start + 1; index < end; index++) {
            char character = input.charAt(index);
            if (!isNameStart(character) && !(character >= '0' && character <= '9')) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNameStart(char character) {
        return character >= 'A' && character <= 'Z' || character >= 'a' && character <= 'z' || character == '_';
    }

    /** Adds the current input line to syntax errors for actionable malformed-save diagnostics. */
    private IllegalArgumentException problem(String message) {
        return new IllegalArgumentException("Line " + lineNumber + ": " + message);
    }
}
