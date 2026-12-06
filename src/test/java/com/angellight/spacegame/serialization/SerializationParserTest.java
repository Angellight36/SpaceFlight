package com.angellight.spacegame.serialization;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.world.CelestialBody;

class SerializationParserTest {
    @Test
    void parsesNestedValuesWithEscapesAndDoublePrecision() {
        SerializationBuffer inner = new SerializationBuffer();
        inner.put("Text", "A\\B\"C\n\t");
        inner.put("Mass", 1.2345678901234567e-120);
        inner.put("ID", Long.MAX_VALUE);
        inner.put("Active", true);
        inner.put("Kind", CelestialBody.Kind.PLANET);
        inner.put("Unicode", "separator \u2028 and next-line \u0085 stay in the string");
        SerializationBuffer root = new SerializationBuffer();
        root.put("Body", inner);
        DataNode body = SerializationParser.parse(root.toString()).get("Body");
        assertEquals("A\\B\"C\n\t", body.get("Text").asString());
        assertEquals(1.2345678901234567e-120, body.get("Mass").asDouble());
        assertEquals(Long.MAX_VALUE, body.get("ID").asLong());
        assertTrue(body.get("Active").asBoolean());
        assertEquals(CelestialBody.Kind.PLANET, body.get("Kind").asEnum(CelestialBody.Kind.class));
        assertEquals("separator \u2028 and next-line \u0085 stay in the string", body.get("Unicode").asString());
    }

    @Test
    void indentationDoesNotMatterAndCollectionsRetainNamedEntries() {
        DataNode data = SerializationParser.parse("Items{\nEntry0{\nValue:3\n}\n Entry1{\nValue:4\n}\nSize:2\n}\nEmpty{\nSize:0\n}\n");
        assertEquals(2, data.get("Items").get("Size").asLong());
        assertEquals(4, data.get("Items").get("Entry1").get("Value").asLong());
        assertEquals(0, data.get("Empty").get("Size").asLong());
    }

    @Test
    void rejectsMalformedStructureAndConversions() {
        for (String input : new String[] {"A:1\nA:2", "A{\nB:2", "}", "A{junk", "NoDelimiter", "A:"}) {
            assertThrows(IllegalArgumentException.class, new Parse(input));
        }
        DataNode data = SerializationParser.parse("A:not-a-number\nB:yes\nC:\"bad\\q\"\n");
        assertThrows(IllegalArgumentException.class, new Convert(data, "missing", 0));
        assertThrows(IllegalArgumentException.class, new Convert(data, "A", 1));
        assertThrows(IllegalArgumentException.class, new Convert(data, "B", 2));
        assertThrows(IllegalArgumentException.class, new Convert(data, "C", 3));
    }

    private record Parse(String text) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { SerializationParser.parse(text); }
    }
    private record Convert(DataNode node, String field, int type) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() {
            DataNode value = node.get(field);
            if (type == 1) {
                value.asDouble();
            }
            if (type == 2) {
                value.asBoolean();
            }
            if (type == 3) {
                value.asString();
            }
        }
    }
}
