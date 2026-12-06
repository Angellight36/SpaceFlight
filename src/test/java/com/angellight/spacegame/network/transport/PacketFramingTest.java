package com.angellight.spacegame.network.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class PacketFramingTest {
    @Test
    void decodesConsecutiveFramesEvenWithOneByteReads() throws IOException {
        var wire = new ByteArrayOutputStream();
        String text = "ß🙂 </pack<pack<packetX";
        PacketFraming.write(wire, PacketFraming.encode(text, 50));
        PacketFraming.write(wire, PacketFraming.encode("", 50));
        PacketFraming.write(wire, PacketFraming.encode("last", 50));
        byte[] bytes = wire.toByteArray();
        for (int buffer : new int[] {1, 1024}) {
            try (var input = new BufferedInputStream(new ByteArrayInputStream(bytes), buffer)) {
                assertEquals(text, PacketFraming.read(input, 50));
                assertEquals("", PacketFraming.read(input, 50));
                assertEquals("last", PacketFraming.read(input, 50));
                assertNull(PacketFraming.read(input, 50));
            }
        }
    }

    @Test
    void rejectsMalformedStreamsAndEnforcesTheUtf8ByteLimit() throws IOException {
        for (String malformed : new String[] {"garbage", "<pack", "<packet>abc", "<packet><packet></packet>", "<packet>abcde</packet>"}) {
            assertThrows(PacketFraming.MalformedFrame.class, new Read(malformed.getBytes(StandardCharsets.UTF_8)));
        }
        byte[] invalidUtf8 = "<packet>?A</packet>".getBytes(StandardCharsets.US_ASCII);
        invalidUtf8[8] = (byte) 0xc3;
        assertThrows(PacketFraming.MalformedFrame.class, new Read(invalidUtf8));

        assertEquals("🙂", PacketFraming.read(new ByteArrayInputStream("<packet>🙂</packet>".getBytes(StandardCharsets.UTF_8)), 4));
        for (String invalid : new String[] {"🙂x", "<packet>", "</packet>", "\uD800"}) {
            assertThrows(IllegalArgumentException.class, new Encode(invalid));
        }
    }

    private record Read(byte[] bytes) implements Executable {
        @Override public void execute() throws IOException { PacketFraming.read(new ByteArrayInputStream(bytes), 4); }
    }

    private record Encode(String text) implements Executable {
        @Override public void execute() { PacketFraming.encode(text, 4); }
    }
}
