package net.ghostnet.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class Wire {
    public static final int VERSION = 1;
    public static final int FRAME_LIMIT = 32 * 1024;
    public static final int HELLO = 1, PROOF = 2, INVENTORY = 3, RECORD = 4, BATCH_END = 5;
    public static final int INVENTORY_LIMIT = 512;
    private static final int MAGIC = 0x474E4554;

    private Wire() {}

    public interface Encoder {
        void write(DataOutputStream out) throws IOException;
    }

    public static byte[] encode(Encoder encoder) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) { encoder.write(out); }
        return bytes.toByteArray();
    }

    public static DataInputStream decode(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    public static void end(DataInputStream in) throws IOException {
        if (in.read() != -1) throw new IOException("Trailing data");
    }

    public static void bytes(DataOutputStream out, byte[] bytes, int max) throws IOException {
        if (bytes.length > max) throw new IOException("Field too large");
        out.writeShort(bytes.length);
        out.write(bytes);
    }

    public static byte[] bytes(DataInputStream in, int max) throws IOException {
        int size = in.readUnsignedShort();
        if (size > max) throw new IOException("Field too large");
        byte[] bytes = new byte[size];
        in.readFully(bytes);
        return bytes;
    }

    public static void text(DataOutputStream out, String text, int limit) throws IOException {
        bytes(out, text.getBytes(StandardCharsets.UTF_8), limit);
    }

    public static String text(DataInputStream in, int limit) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes(in, limit))).toString();
    }

    public static void uuid(DataOutputStream out, UUID uuid) throws IOException {
        out.writeLong(uuid.getMostSignificantBits());
        out.writeLong(uuid.getLeastSignificantBits());
    }

    public static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    public static final class Frame {
        public final int type;
        public final byte[] body;

        private Frame(int type, byte[] body) {
            this.type = type;
            this.body = body;
        }
    }

    public static void writeFrame(OutputStream stream, int type, byte[] body) throws IOException {
        if (body.length > FRAME_LIMIT || type < HELLO || type > BATCH_END) {
            throw new IOException("Invalid frame");
        }
        DataOutputStream out = new DataOutputStream(stream);
        out.writeInt(MAGIC);
        out.writeByte(VERSION);
        out.writeByte(type);
        out.writeInt(body.length);
        out.write(body);
        out.flush();
    }

    public static Frame readFrame(InputStream stream) throws IOException {
        DataInputStream in = new DataInputStream(stream);
        if (in.readInt() != MAGIC || in.readUnsignedByte() != VERSION) {
            throw new IOException("Unsupported protocol");
        }
        int type = in.readUnsignedByte();
        int length = in.readInt();
        if (length < 0 || length > FRAME_LIMIT || type < HELLO || type > BATCH_END) {
            throw new IOException("Invalid frame header");
        }
        byte[] body = new byte[length];
        in.readFully(body);
        return new Frame(type, body);
    }
}
