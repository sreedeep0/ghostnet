package net.ghostnet.core;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class Envelope {
    public static final int MESSAGE = 1, RECEIPT = 2;
    public static final int MAX_TEXT = 4096;
    public static final long LIFETIME = 24L * 60 * 60 * 1000;
    public static final int MAX_HOPS = 6;
    private static final long CLOCK_SKEW = 5 * 60 * 1000L;
    private static final int MAX_PAYLOAD = MAX_TEXT + 512;
    public final int kind;
    public final UUID id;
    public final long created;
    public final Peer sender;
    public final String recipient;
    private final byte[] payload;
    private final byte[] signature;

    private Envelope(int kind, UUID id, long created, Peer sender, String recipient,
                     byte[] payload, byte[] signature) {
        this.kind = kind;
        this.id = id;
        this.created = created;
        this.sender = sender;
        this.recipient = recipient;
        this.payload = payload;
        this.signature = signature;
    }

    private byte[] header() throws IOException {
        return Wire.encode(out -> {
            out.writeByte(Wire.VERSION);
            out.writeByte(kind);
            Wire.uuid(out, id);
            out.writeLong(created);
            Wire.bytes(out, sender.encode(), Peer.CARD_LIMIT);
            Wire.text(out, recipient, 64);
        });
    }

    private byte[] authenticated() throws IOException {
        return Wire.encode(out -> {
            out.write(header());
            Wire.bytes(out, payload, MAX_PAYLOAD);
        });
    }

    public byte[] encode() throws IOException {
        return Wire.encode(out -> {
            out.write(authenticated());
            Wire.bytes(out, signature, 96);
        });
    }

    public static Envelope decode(byte[] encoded) throws IOException, GeneralSecurityException {
        DataInputStream in = Wire.decode(encoded);
        if (in.readUnsignedByte() != Wire.VERSION) throw new IOException("Unsupported envelope version");
        int kind = in.readUnsignedByte();
        UUID id = Wire.uuid(in);
        long created = in.readLong();
        Peer sender = Peer.decode(Wire.bytes(in, Peer.CARD_LIMIT));
        String recipient = Wire.text(in, 64);
        byte[] payload = Wire.bytes(in, MAX_PAYLOAD);
        byte[] signature = Wire.bytes(in, 96);
        Wire.end(in);
        if (created < 0 || !Peer.isId(recipient) || sender.id.equals(recipient)
                || (kind == RECEIPT && payload.length != 16)
                || (kind == MESSAGE && payload.length < 286)
                || (kind != RECEIPT && kind != MESSAGE)) throw new IOException("Invalid envelope");
        return new Envelope(kind, id, created, sender, recipient, payload, signature);
    }

    public boolean valid(long now) throws IOException, GeneralSecurityException {
        return created <= now + CLOCK_SKEW && created > now - LIFETIME
                && Identity.verifies(sender, authenticated(), signature);
    }

    public static Envelope message(Identity from, Peer to, String text, long now)
            throws IOException, GeneralSecurityException {
        byte[] plain = text.getBytes(StandardCharsets.UTF_8);
        if (text.trim().isEmpty() || plain.length > MAX_TEXT || from.peer.id.equals(to.id)) {
            throw new IOException("Enter a message of up to 4096 UTF-8 bytes");
        }
        byte[] key = Identity.random(32);
        byte[] nonce = Identity.random(12);
        byte[] wrapped = Identity.wrap(to, key);
        UUID id = UUID.randomUUID();
        Envelope draft = new Envelope(MESSAGE, id, now, from.peer, to.id, new byte[0], new byte[0]);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(draft.header());
        byte[] encrypted = cipher.doFinal(plain);
        byte[] payload = Wire.encode(out -> {
            Wire.bytes(out, wrapped, 256);
            out.write(nonce);
            out.write(encrypted);
        });
        return signed(from, MESSAGE, id, now, to.id, payload);
    }

    public String open(Identity local) throws IOException, GeneralSecurityException {
        if (kind != MESSAGE || !recipient.equals(local.peer.id)) {
            throw new GeneralSecurityException("Incorrect recipient");
        }
        if (!Identity.verifies(sender, authenticated(), signature)) {
            throw new GeneralSecurityException("Invalid message signature");
        }
        DataInputStream in = Wire.decode(payload);
        byte[] wrapped = Wire.bytes(in, 256);
        byte[] nonce = new byte[12];
        in.readFully(nonce);
        byte[] encrypted = new byte[in.available()];
        in.readFully(encrypted);
        byte[] key = local.unwrap(wrapped);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(header());
        byte[] plain = cipher.doFinal(encrypted);
        if (plain.length > MAX_TEXT) throw new IOException("Message too large");
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(plain)).toString();
    }

    public static Envelope receipt(Identity from, Envelope original, long now)
            throws IOException, GeneralSecurityException {
        if (original.kind != MESSAGE || !from.peer.id.equals(original.recipient)) {
            throw new IOException("Incorrect receipt signer");
        }
        byte[] payload = Wire.encode(out -> Wire.uuid(out, original.id));
        return signed(from, RECEIPT, UUID.randomUUID(), now, original.sender.id, payload);
    }

    public UUID receiptFor() throws IOException {
        if (kind != RECEIPT) throw new IOException("Incorrect receipt type");
        return Wire.uuid(Wire.decode(payload));
    }

    private static Envelope signed(Identity local, int kind, UUID id, long now,
                                   String recipient, byte[] payload)
            throws IOException, GeneralSecurityException {
        Envelope draft = new Envelope(kind, id, now, local.peer, recipient, payload, new byte[0]);
        return new Envelope(kind, id, now, local.peer, recipient, payload,
                local.sign(draft.authenticated()));
    }
}
