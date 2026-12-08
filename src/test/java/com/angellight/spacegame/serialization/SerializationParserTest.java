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
    void recognizesEachSupportedLineEndingAndRetainsTrailingEmptyLines() {
        for (String lineEnding : new String[] {"\n", "\r\n", "\r"}) {
            DataNode data = SerializationParser.parse("First:1" + lineEnding + "Second:2" + lineEnding);
            assertEquals(1, data.get("First").asLong());
            assertEquals(2, data.get("Second").asLong());
        }
        DataNode mixed = SerializationParser.parse("First:1\r\nSecond:2\rThird:3\n");
        assertEquals(3, mixed.get("Third").asLong());
    }

    @Test
    void malformedFieldNamesKeepTheOriginalLineAndDiagnostic() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, new Parse("First:1\r\n\n Bad-Name :2"));
        assertEquals("Line 3: invalid field name: Bad-Name", failure.getMessage());
        assertThrows(IllegalArgumentException.class, new Parse("9First:1"));
        assertThrows(IllegalArgumentException.class, new Parse("Name\u2028Suffix:1"));
    }

    @Test
    void parsesLargeNestedSnapshotRepeatedlyWithStableValues() {
        StringBuilder text = new StringBuilder(14000);
        text.append("World{\nEntities{\n");
        for (int index = 0; index < 128; index++) {
            text.append("Entity").append(index).append("{\nID:").append(index + 1).append("\nPhysics{\nX:").append(index * 1.25).append("\nSpeed:").append(index * 0.5).append("\n}\nVisible:true\n}\n");
        }
        text.append("Size:128\n}\n}\n");
        String snapshot = text.toString();
        for (int repeat = 0; repeat < 8; repeat++) {
            DataNode entities = SerializationParser.parse(snapshot).get("World").get("Entities");
            assertEquals(128, entities.get("Size").asLong());
            assertEquals(63.5, entities.get("Entity127").get("Physics").get("Speed").asDouble());
            assertEquals(157.5, entities.get("Entity126").get("Physics").get("X").asDouble());
        }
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
