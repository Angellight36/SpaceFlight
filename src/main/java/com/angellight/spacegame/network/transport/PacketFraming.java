package com.angellight.spacegame.network.transport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Delimits strict UTF-8 payloads without inspecting their application format. */
final class PacketFraming {
    private static final String START = "<packet>";
    private static final String END = "</packet>";
    private static final byte[] OPEN = START.getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CLOSE = END.getBytes(StandardCharsets.US_ASCII);

    private PacketFraming() { }

    /** Validates reserved markers and encodes a payload as strict UTF-8 bytes. */
    static byte[] encode(String text, int maxBytes) {
        Objects.requireNonNull(text, "payload");
        if (text.contains(START) || text.contains(END)) {
            throw new IllegalArgumentException("Payload contains a reserved packet marker");
        }
        if (text.length() > maxBytes) {
            throw new IllegalArgumentException("Payload exceeds " + maxBytes + " UTF-8 bytes");
        }
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(text));
            if (encoded.remaining() > maxBytes) {
                throw new IllegalArgumentException("Payload exceeds " + maxBytes + " UTF-8 bytes");
            }
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException invalid) {
            throw new IllegalArgumentException("Payload contains invalid Unicode", invalid);
        }
    }

    /** Writes one complete marker-delimited payload and flushes the output stream. */
    static void write(OutputStream output, byte[] payload) throws IOException {
        output.write(OPEN);
        output.write(payload);
        output.write(CLOSE);
        output.flush();
    }

    /** Returns the next decoded frame, or null only when the stream is cleanly closed between frames. */
    static String read(InputStream input, int maxBytes) throws IOException {
        Decoded frame = readFrame(input, maxBytes);
        return frame == null ? null : frame.text();
    }

    /** Returns wire bytes for a payload after both ASCII markers are added. */
    static int framedBytes(int payloadBytes) { return payloadBytes + OPEN.length + CLOSE.length; }

    /** Reads one exact frame while detecting incomplete, nested, oversized, or invalid UTF-8 payloads. */
    static Decoded readFrame(InputStream input, int maxBytes) throws IOException {
        int first = input.read();
        if (first < 0) {
            return null;
        }
        if (first != OPEN[0]) {
            throw new MalformedFrame("Expected opening packet marker");
        }
        for (int i = 1; i < OPEN.length; i++) {
            if (input.read() != OPEN[i]) {
                throw new MalformedFrame("Invalid or incomplete opening packet marker");
            }
        }

        ByteArrayOutputStream payload = new ByteArrayOutputStream(Math.min(maxBytes, 4096));
        byte[] candidate = new byte[CLOSE.length];
        int length = 0;
        while (true) {
            int next = input.read();
            if (next < 0) {
                throw new MalformedFrame("Incomplete packet at end of stream");
            }
            if (next == '<') {
                append(payload, candidate, length, maxBytes);
                candidate[0] = (byte) next;
                length = 1;
            } else if (length > 0) {
                candidate[length++] = (byte) next;
                boolean closing = prefix(candidate, length, CLOSE);
                boolean opening = prefix(candidate, length, OPEN);
                if (closing && length == CLOSE.length) {
                    return new Decoded(decode(payload), payload.size());
                }
                if (opening && length == OPEN.length) {
                    throw new MalformedFrame("Nested opening packet marker");
                }
                if (!closing && !opening) {
                    append(payload, candidate, length, maxBytes);
                    length = 0;
                }
            } else {
                if (payload.size() == maxBytes) {
                    throw new MalformedFrame("Packet payload exceeds " + maxBytes + " UTF-8 bytes");
                }
                payload.write(next);
            }
        }
    }

    record Decoded(String text, int bytes) { }

    /** Tests the buffered marker prefix without consuming bytes from the candidate payload. */
    private static boolean prefix(byte[] candidate, int length, byte[] marker) {
        if (length > marker.length) {
            return false;
        }
        for (int i = 0; i < length; i++) if (candidate[i] != marker[i]) {
            return false;
        }
        return true;
    }

    /** Appends possible marker bytes while enforcing the payload bound before writing. */
    private static void append(ByteArrayOutputStream output, byte[] bytes, int length, int maxBytes) throws IOException {
        if (length > maxBytes - output.size()) {
            throw new MalformedFrame("Packet payload exceeds " + maxBytes + " UTF-8 bytes");
        }
        output.write(bytes, 0, length);
    }

    /** Decodes the collected frame payload with malformed/unmappable UTF-8 rejected. */
    private static String decode(ByteArrayOutputStream payload) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload.toByteArray())).toString();
        } catch (CharacterCodingException invalid) {
            throw new MalformedFrame("Packet payload is not valid UTF-8");
        }
    }

    static final class MalformedFrame extends IOException {
        MalformedFrame(String message) { super(message); }
    }
}
