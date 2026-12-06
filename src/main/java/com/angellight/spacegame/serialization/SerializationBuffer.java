package com.angellight.spacegame.serialization;

/** Builds the human-readable named-section format from supported scalars and codec-backed values. */
public class SerializationBuffer {
    private final StringBuilder stuff = new StringBuilder();

    /** Starts a named subsection and increases indentation for subsequent entries. */
    private void start(String what) {
        stuff.append(what).append("{\n");
    }

    /** Closes the current subsection and restores its parent's indentation. */
    private void end() {
        stuff.append("}\n");
    }

    /** Writes one escaped scalar or null entry at the current subsection depth. */
    private void putValue(String what, String x) {
        stuff.append(what).append(":").append(x).append("\n");
    }

    /** Serializes a typed object through its own codec; use putNull for an absent object. */
    public <T extends CodecBacked<T>> void put(String what, T x) {
        java.util.Objects.requireNonNull(x, what);
        put(what, x.getCodec().serialize(x));
    }

    /** Writes the Number's textual value; finite doubles round-trip through DataNode.asDouble(). */
    public void put(String what, Number x) {
        putValue(what, x.toString());
    }

    /** Writes an unquoted boolean. */
    public void put(String what, boolean x) {
        putValue(what, Boolean.toString(x));
    }

    /** Writes a character as a quoted, escaped string. */
    public void put(String what, char x) {
        put(what, Character.toString(x));
    }

    /** Writes the enum constant's name rather than its display string. */
    public void put(String what, Enum<?> x) {
        putValue(what, x.name());
    }

    /** Writes a quoted string with escaped backslashes, quotes and line/tab characters. */
    public void put(String what, String x) {
        putValue(what, "\"" + escape(x) + "\"");
    }

    /** Writes an explicit null scalar, distinguishable from the quoted string "null". */
    public void putNull(String what) {
        putValue(what, "null");
    }

    /** Nests an already constructed buffer under a named section. */
    public void put(String what, SerializationBuffer x) {
        start(what);
        stuff.append(x.toString().indent(4));
        end();
    }

    /** Writes a homogeneous typed collection using Entry0..EntryN and Size. */
    public <T extends CodecBacked<T>> void put(String what, Iterable<T> objects) {
        SerializationBuffer data = new SerializationBuffer();

        int index = 0;

        for (T object : objects) {
            data.put("Entry" + index, object);
            index++;
        }

        data.put("Size", index);

        put(what, data);
    }

    /** Writes ordered numeric references with the same indexed collection layout. */
    public void putIDs(String what, Iterable<Long> ids) {
        SerializationBuffer data = new SerializationBuffer();
        int index = 0;
        for (Long id : ids) {
            data.put("Entry" + index, id);
            index++;
        }
        data.put("Size", index);
        put(what, data);
    }

    /** Escapes string control characters so one value cannot alter the surrounding format. */
    private String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    @Override
    public String toString() {
        return stuff.toString();
    }
}
