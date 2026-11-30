package net.ghostnet.core;

import java.io.DataInputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.regex.Pattern;

public final class Peer {
    public static final int CARD_LIMIT = 1024;
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final Pattern ID_PATTERN = Pattern.compile("[a-f0-9]{64}");
    public final String name;
    public final String id;
    final PublicKey encryption;
    final PublicKey signing;

    public Peer(String name, PublicKey encryption, PublicKey signing)
            throws IOException, GeneralSecurityException {
        String clean = name.trim();
        if (clean.isEmpty() || clean.length() > 40 || clean.codePoints().anyMatch(Character::isISOControl)) {
            throw new IOException("Invalid display name");
        }
        if (!(encryption instanceof RSAPublicKey)
                || ((RSAPublicKey) encryption).getModulus().bitLength() != 2048) {
            throw new GeneralSecurityException("Unsupported encryption key");
        }
        this.name = clean;
        this.encryption = encryption;
        this.signing = signing;
        byte[] keys = Wire.encode(out -> {
            Wire.bytes(out, encryption.getEncoded(), 400);
            Wire.bytes(out, signing.getEncoded(), 160);
        });
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(keys);
        char[] fingerprint = new char[digest.length * 2];
        for (int i = 0; i < digest.length; i++) {
            fingerprint[2*i] = HEX[(digest[i] & 255) >>> 4];
            fingerprint[2*i+1] = HEX[digest[i] & 15];
        }
        this.id = new String(fingerprint);
    }

    public static boolean isId(String id) { return ID_PATTERN.matcher(id).matches(); }

    public byte[] encode() throws IOException {
        return Wire.encode(out -> {
            Wire.text(out, name, 160);
            Wire.bytes(out, encryption.getEncoded(), 400);
            Wire.bytes(out, signing.getEncoded(), 160);
        });
    }

    public String card() throws IOException {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(encode());
    }

    public static Peer fromCard(String text) throws IOException, GeneralSecurityException {
        String card = text.trim();
        if (card.length() > CARD_LIMIT * 2) throw new IOException("Contact card too large");
        try {
            return decode(Base64.getUrlDecoder().decode(card));
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid contact card", ex);
        }
    }

    public static Peer decode(byte[] bytes) throws IOException, GeneralSecurityException {
        if (bytes.length > CARD_LIMIT) throw new IOException("Contact card too large");
        DataInputStream in = Wire.decode(bytes);
        String name = Wire.text(in, 160);
        PublicKey encryption = KeyFactory.getInstance("RSA").generatePublic(
                new X509EncodedKeySpec(Wire.bytes(in, 400)));
        PublicKey signing = KeyFactory.getInstance("EC").generatePublic(
                new X509EncodedKeySpec(Wire.bytes(in, 160)));
        Wire.end(in);
        return new Peer(name, encryption, signing);
    }
}
