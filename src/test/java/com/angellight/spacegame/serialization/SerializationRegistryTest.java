package com.angellight.spacegame.serialization;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Vec2;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

class SerializationRegistryTest {
    @Test
    void vectorCodecRoundTripsThroughExplicitRegistry() {
        Vec2 original = new Vec2(1.2345678901234567e120, -4.5e-200);
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("Position", original);
        DataNode root = SerializationParser.parse(buffer.toString());
        SerializationRegistry registry = new SerializationRegistry();
        registry.register(Vec2.class, original.getCodec());
        Vec2 copy = registry.deserialize(Vec2.class, root.get("Position"));
        assertEquals(original.x, copy.x);
        assertEquals(original.y, copy.y);
        assertNotSame(original, copy);
        assertSame(original.getCodec(), copy.getCodec());
    }

    @Test
    void absentAndDuplicateCodecsAreRejected() {
        SerializationRegistry registry = new SerializationRegistry();
        DataNode node = SerializationParser.parse("X:1\nY:2\n");
        assertThrows(IllegalArgumentException.class, new Missing(registry, node));
        registry.register(Vec2.class, new Vec2.Codec());
        assertTrue(registry.getCodec(Vec2.class) instanceof Vec2.Codec);
        assertThrows(IllegalArgumentException.class, new Duplicate(registry));
        assertThrows(IllegalArgumentException.class, new Unbound(node));
    }

    @Test
    void typedCollectionsRoundTripWithoutReflectionOrObjectFallback() {
        java.util.List<Vec2> vectors = java.util.List.of(new Vec2(1, -2), new Vec2(3, 4));
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("Vectors", vectors);
        buffer.put("Empty", java.util.List.<Vec2>of());
        SerializationRegistry registry = new SerializationRegistry();
        registry.register(Vec2.class, new Vec2.Codec());
        DataNode data = registry.bind(SerializationParser.parse(buffer.toString()));
        java.util.List<DataNode> entries = data.get("Vectors").entries();
        assertEquals(2, entries.size());
        assertEquals(-2, entries.get(0).asObject(Vec2.class).y);
        assertEquals(3, entries.get(1).asObject(Vec2.class).x);
        assertTrue(data.get("Empty").entries().isEmpty());
    }

    @Test
    void codecBackedValuesRoundTripAsSingleValuesAndCollectionEntries() {
        CodecValue original = new CodecValue("example");
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("Single", original);
        buffer.put("Collection", List.of(original));
        SerializationRegistry registry = new SerializationRegistry();
        registry.register(CodecValue.class, original.getCodec());
        DataNode data = registry.bind(SerializationParser.parse(buffer.toString()));
        assertEquals(original, data.get("Single").asObject(CodecValue.class));
        assertEquals(original, data.get("Collection").entries().get(0).asObject(CodecValue.class));
    }

    private record CodecValue(String value) implements CodecBacked<CodecValue> {
        @Override
        public SerializationCodec<CodecValue> getCodec() {
            return new ValueCodec();
        }
    }

    private static final class ValueCodec implements SerializationCodec<CodecValue> {
        @Override
        public SerializationBuffer serialize(CodecValue value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Value", value.value());
            return data;
        }

        @Override
        public CodecValue deserialize(DataNode data) {
            return new CodecValue(data.get("Value").asString());
        }
    }

    @Test
    void compilerAcceptsSupportedValuesAndRejectsArbitraryObjects() throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "Tests require the JDK compiler");
        Path classes = Path.of(SerializationBuffer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path output = Path.of("build", "tmp", "serialization-type-check");
        Files.createDirectories(output);
        List<String> options = List.of("-proc:none", "-classpath", classes.toString(), "-d", output.toString());
        String imports = "import com.angellight.spacegame.serialization.*; import com.angellight.spacegame.math.Vec2; ";
        Source valid = new Source("Valid", imports + "class Valid { void write(SerializationBuffer b, Vec2 v) { b.put(\"v\", v); b.put(\"values\", java.util.List.of(v)); } }");
        Source invalid = new Source("Invalid", imports + "class Invalid { void write(SerializationBuffer b) { b.put(\"v\", new Object()); } }");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        assertTrue(compiler.getTask(null, null, diagnostics, options, null, List.of(valid)).call(), diagnostics.getDiagnostics().toString());
        assertFalse(compiler.getTask(null, null, diagnostics, options, null, List.of(invalid)).call());
    }

    private static final class Source extends SimpleJavaFileObject {
        private final String text;
        private Source(String name, String text) {
            super(URI.create("string:///" + name + ".java"), JavaFileObject.Kind.SOURCE);
            this.text = text;
        }
        @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) { return text; }
    }

    private record Missing(SerializationRegistry registry, DataNode node) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { registry.deserialize(Vec2.class, node); }
    }
    private record Duplicate(SerializationRegistry registry) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { registry.register(Vec2.class, new Vec2.Codec()); }
    }
    private record Unbound(DataNode node) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { node.asObject(Vec2.class); }
    }
}
