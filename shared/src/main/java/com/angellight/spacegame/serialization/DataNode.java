package com.angellight.spacegame.serialization;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Collections;

/**
 * Represents a single node within a parsed serialization tree.
 *
 * A node represents either a scalar value or a section
 * containing named child nodes.
 *
 * This class is independent of the objects being deserialized.
 * It provides access to parsed data and converts scalar values
 * into requested Java types.
 */
public final class DataNode {

    /** The raw serialized value, or null for a section. */
    private final String value;

    /** The named child nodes, or null for a scalar. */
    private final Map<String, DataNode> children;

    /** The location of this node within the serialized hierarchy. */
    private final String path;
    private final SerializationRegistry registry;
    private final DeserializationContext context;

    /**
     * Constructs a node from parsed serialization data.
     *
     * @param value original scalar spelling, including quotes and escapes, or {@code null} for a section
     * @param children fields keyed by name, defensively copied, or {@code null} for a scalar
     * @param path hierarchical field name used to qualify parsing and conversion errors
     */
    DataNode(String value, Map<String, DataNode> children, String path) {
        this(value, children, path, null, null);
    }

    private DataNode(String value, Map<String, DataNode> children, String path, SerializationRegistry registry, DeserializationContext context) {
        this.value = value;
        this.registry = registry;
        this.context = context;

        if (children == null) {
            this.children = null;
        } else {
            this.children = Map.copyOf(children);
        }

        this.path = path;
    }

    /**
     * Retrieves a named child from this section.
     *
     * @param name exact field name within this section
     * @return child node carrying this node's codec registry and load context
     * @throws IllegalArgumentException if this node is a scalar or the field is absent
     */
    public DataNode get(String name) {
        if (children == null) {
            throw error("expected section");
        }

        DataNode child = children.get(name);

        if (child == null) {
            throw error("missing field '" + name + "'");
        }

        return new DataNode(child.value, child.children, child.path, registry, context);
    }

    /** Binds codecs to this node, retaining the existing load context or creating one if absent. */
    DataNode withRegistry(SerializationRegistry registry) {
        DeserializationContext load = context;
        if (load == null) {
            load = new DeserializationContext();
        }
        return new DataNode(value, children, path, registry, load);
    }

    /** Binds codecs with a fresh identity context so independent loads do not share reconstructed objects. */
    DataNode forNewLoad(SerializationRegistry registry) {
        return new DataNode(value, children, path, registry, new DeserializationContext());
    }

    /**
     * Returns the identity table shared only by this load and its nested codecs.
     *
     * @return the identity table shared only by this load and its nested codecs
     * @throws IllegalArgumentException if this node is not associated with a load context
     */
    public DeserializationContext context() {
        if (context == null) {
            throw error("no deserialization context associated with this node");
        }
        return context;
    }

    /**
     * Reports the explicit unquoted null scalar.
     *
     * @return {@code true} only for the unquoted null scalar
     */
    public boolean isNull() {
        return value != null && value.equals("null");
    }

    /**
     * Reads a Size/EntryN collection, requiring exactly the declared indexed fields.
     *
     * @return child nodes in ascending entry index order
     */
    public List<DataNode> entries() {
        Map<String, DataNode> fields = children();
        long size = get("Size").asLong();
        if (size < 0 || size > Integer.MAX_VALUE || fields.size() != size + 1) {
            throw error("invalid indexed collection size: " + size);
        }
        List<DataNode> entries = new ArrayList<>((int) size);
        for (int index = 0; index < size; index++) {
            entries.add(get("Entry" + index));
        }
        return List.copyOf(entries);
    }

    /**
     * Reconstructs this section using the registry associated with the current load.
     *
     * @param <T> Java type represented by the codec or load operation
     * @param type runtime class used for codec lookup and type checking
     * @return reconstructed value of the requested type
     */
    public <T> T asObject(Class<T> type) {
        if (registry == null) {
            throw error("no serialization registry associated with this node");
        }
        return registry.deserialize(type, this);
    }

    /**
     * Returns the complete, unmodifiable map of child nodes.
     *
     * @return all children belonging to this section
     * @throws IllegalArgumentException if this is not a section
     */
    public Map<String, DataNode> children() {
        if (children == null) {
            throw error("expected section");
        }

        if (registry == null) {
            return children;
        }
        Map<String, DataNode> bound = new LinkedHashMap<>();
        for (Map.Entry<String, DataNode> entry : children.entrySet()) {
            DataNode child = entry.getValue();
            bound.put(entry.getKey(), new DataNode(child.value, child.children, child.path, registry, context));
        }
        return Collections.unmodifiableMap(bound);
    }

    /**
     * Returns the original scalar value without converting it.
     *
     * @return the raw serialized value
     * @throws IllegalArgumentException if this is not a scalar
     */
    public String raw() {
        if (value == null) {
            throw error("expected scalar");
        }

        return value;
    }

    /**
     * Interprets this scalar as a long integer.
     *
     * @return the parsed long value
     * @throws IllegalArgumentException if the value is invalid
     *         or this node is not a scalar
     */
    public long asLong() {
        try {
            return Long.parseLong(raw());
        } catch (NumberFormatException error) {
            throw error("invalid long: " + raw());
        }
    }

    /**
     * Interprets this scalar as a finite double.
     *
     * Scientific notation is supported.
     * NaN and positive or negative infinity are rejected.
     *
     * @return the parsed double value
     * @throws IllegalArgumentException if the value is invalid,
     *         non-finite, or this node is not a scalar
     */
    public double asDouble() {
        try {
            double number = Double.parseDouble(raw());

            if (!Double.isFinite(number)) {
                throw error("number must be finite");
            }

            return number;
        } catch (NumberFormatException error) {
            throw error("invalid double: " + raw());
        }
    }

    /**
     * Interprets this scalar as a boolean.
     *
     * Only the exact values "true" and "false" are accepted.
     *
     * @return the parsed boolean value
     * @throws IllegalArgumentException if the value is invalid
     *         or this node is not a scalar
     */
    public boolean asBoolean() {
        if (raw().equals("true")) {
            return true;
        }

        if (raw().equals("false")) {
            return false;
        }

        throw error("invalid boolean: " + raw());
    }

    /**
     * Interprets this scalar as a constant of the specified enum.
     *
     * The serialized value must exactly match the constant's name.
     *
     * @param <T> enum whose declared constants are valid values for this field
     * @param type enum class used to match the serialized constant name
     * @return constant with the exact serialized name
     * @throws IllegalArgumentException if no matching constant exists
     *         or this node is not a scalar
     */
    public <T extends Enum<T>> T asEnum(Class<T> type) {
        try {
            return Enum.valueOf(type, raw());
        } catch (IllegalArgumentException error) {
            throw error("invalid " + type.getSimpleName() + ": " + raw());
        }
    }

    /**
     * Interprets this scalar as a quoted string.
     *
     * Removes the surrounding quotation marks and converts
     * supported escape sequences into their original characters.
     *
     * @return the decoded string
     * @throws IllegalArgumentException if the string contains
     *         invalid quoting or escape sequences, or this node
     *         is not a scalar
     */
    public String asString() {
        String text = raw();

        if (text.length() < 2 || text.charAt(0) != '"' || text.charAt(text.length() - 1) != '"') {
            throw error("expected quoted string");
        }

        StringBuilder result = new StringBuilder();

        for (int i = 1; i < text.length() - 1; i++) {
            char c = text.charAt(i);

            if (c == '"') {
                throw error("unescaped quote");
            }

            if (c != '\\') {
                result.append(c);
                continue;
            }

            if (++i >= text.length() - 1) {
                throw error("incomplete escape");
            }

            switch (text.charAt(i)) {
                case '\\':
                    result.append('\\');
                    break;
                case '"':
                    result.append('"');
                    break;
                case 'n':
                    result.append('\n');
                    break;
                case 'r':
                    result.append('\r');
                    break;
                case 't':
                    result.append('\t');
                    break;
                default:
                    throw error("invalid escape: " + text.charAt(i));
            }
        }

        return result.toString();
    }

    /**
     * Creates an exception that includes this node's location
     * within the serialized hierarchy.
     *
     * @param message the description of the error
     * @return the constructed exception
     */
    private IllegalArgumentException error(String message) {
        return new IllegalArgumentException(path + ": " + message);
    }
}
