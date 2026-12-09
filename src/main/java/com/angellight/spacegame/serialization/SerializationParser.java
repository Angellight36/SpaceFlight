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

    /**
     * Indentation is ignored; braces, field names and scalar lines define structure.
     *
     * @param input complete serialized text to parse
     * @return parsed root node, without a bound codec registry or load context
     */
    public static DataNode parse(String input) {
        return parse(input, Integer.MAX_VALUE);
    }

    /**
     * Parses a document with a maximum number of nested named sections.
     *
     * @param input complete serialized text to parse
     * @param maxSectionDepth greatest allowed nested section depth below the document root, zero for scalar fields
     *     only
     * @return parsed root node, without a bound codec registry or load context
     * @throws IllegalArgumentException if the depth limit is negative or the input is malformed or exceeds the
     *     limit
     */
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
            findCurrentLineBoundaries();
            offset = findNextLineStart();
            lineNumber++;
            hasMoreLines = lineEnd < input.length();

            int start = trimStart(lineStart, lineEnd);
            int end = trimEnd(start, lineEnd);
            if (start == end) {
                continue;
            }
            if (end - start == 1 && input.charAt(start) == '}') {
                return closeSection(path, depth, children);
            }
            int delimiter = findFieldDelimiter(start, end);
            if (delimiter - start < 1) {
                throw problem("expected name followed by ':' or '{'");
            }
            String name = parseFieldName(start, delimiter);
            if (children.containsKey(name)) {
                throw problem("duplicate field: " + path + "." + name);
            }
            DataNode child = parseFieldValue(path, name, depth, maxSectionDepth, delimiter);
            children.put(name, child);
        }
        if (depth > 0) {
            throw problem("unclosed section " + path);
        }
        return new DataNode(null, children, path);
    }

    /** Checks a section terminator and creates its node after its recursive body is complete. */
    private DataNode closeSection(String path, int depth, Map<String, DataNode> children) {
        if (depth == 0) {
            throw problem("unexpected closing brace");
        }
        return new DataNode(null, children, path);
    }

    /** Finds the first colon or opening brace while preserving the original delimiter scan. */
    private int findFieldDelimiter(int start, int end) {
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
        return brace >= 0 && (colon < 0 || brace < colon) ? brace : colon;
    }

    /** Trims and validates a field name, returning the string used as its map key. */
    private String parseFieldName(int start, int delimiter) {
        int nameStart = trimStart(start, delimiter);
        int nameEnd = trimEnd(nameStart, delimiter);
        if (!isValidName(nameStart, nameEnd)) {
            throw problem("invalid field name: " + input.substring(nameStart, nameEnd));
        }
        return input.substring(nameStart, nameEnd);
    }

    /** Parses either a nested section or its scalar value; nested sections recurse through section(). */
    private DataNode parseFieldValue(String path, String name, int depth, int maxSectionDepth, int delimiter) {
        if (input.charAt(delimiter) == '{') {
            int trailingStart = trimStart(delimiter + 1, lineEnd);
            if (trailingStart != trimEnd(trailingStart, lineEnd)) {
                throw problem("unexpected text after opening brace");
            }
            if (depth == maxSectionDepth) {
                throw problem("section nesting exceeds " + maxSectionDepth);
            }
            return section(path + "." + name, depth + 1, maxSectionDepth);
        }
        int scalarStart = trimStart(delimiter + 1, lineEnd);
        int scalarEnd = trimEnd(scalarStart, lineEnd);
        if (scalarStart == scalarEnd) {
            throw problem("empty scalar for " + name);
        }
        return new DataNode(input.substring(scalarStart, scalarEnd), null, path + "." + name);
    }

    /**
     * Determines the current line's boundaries starting at offset.
     * Mutates lineStart and lineEnd without advancing offset.
     * The ending boundary is exclusive and excludes line separators.
     */
    private void findCurrentLineBoundaries() {
        lineStart = offset;
        int end = offset;
        while (end < input.length() && input.charAt(end) != '\r' && input.charAt(end) != '\n') {
            end++;
        }
        lineEnd = end;
    }

    /**
     * Calculates the next line's starting offset using the current lineEnd.
     * Accounts for CR, LF, and CRLF line separators.
     * Does not modify parser state.
     *
     * @return the next line's offset, or input.length() + 1 when no lines remain
     */
    private int findNextLineStart() {
        if (lineEnd == input.length()) {
            return lineEnd + 1;
        }
        int nextOffset = lineEnd + 1;
        if (input.charAt(lineEnd) == '\r' && nextOffset < input.length() && input.charAt(nextOffset) == '\n') {
            nextOffset++;
        }
        return nextOffset;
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
