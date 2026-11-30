package net.ghostnet.core;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.MGF1ParameterSpec;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

public final class Identity {
    static final SecureRandom RANDOM = new SecureRandom();
    private static final OAEPParameterSpec OAEP = new OAEPParameterSpec(
            "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
    public final Peer peer;
    private final PrivateKey encryption;
    private final PrivateKey signing;

    public Identity(String name, KeyPair encryption, KeyPair signing)
            throws IOException, GeneralSecurityException {
        this.peer = new Peer(name, encryption.getPublic(), signing.getPublic());
        this.encryption = encryption.getPrivate();
        this.signing = signing.getPrivate();
    }

    public static KeyPair encryptionKeys() throws GeneralSecurityException {
        KeyPairGenerator keys = KeyPairGenerator.getInstance("RSA");
        keys.initialize(2048);
        return keys.generateKeyPair();
    }

    public static KeyPair signingKeys() throws GeneralSecurityException {
        KeyPairGenerator keys = KeyPairGenerator.getInstance("EC");
        keys.initialize(new ECGenParameterSpec("secp256r1"));
        return keys.generateKeyPair();
    }

    public static Identity generate(String name) throws IOException, GeneralSecurityException {
        return new Identity(name, encryptionKeys(), signingKeys());
    }

    public static byte[] random(int length) {
        byte[] result = new byte[length];
        RANDOM.nextBytes(result);
        return result;
    }

    static byte[] wrap(Peer recipient, byte[] bytes) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
        cipher.init(Cipher.ENCRYPT_MODE, recipient.encryption, OAEP);
        return cipher.doFinal(bytes);
    }

    byte[] unwrap(byte[] bytes) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
        cipher.init(Cipher.DECRYPT_MODE, encryption, OAEP);
        return cipher.doFinal(bytes);
    }

    public byte[] sign(byte[] data) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(signing);
        signature.update(data);
        return signature.sign();
    }

    public static boolean verifies(Peer peer, byte[] data, byte[] signed)
            throws GeneralSecurityException {
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initVerify(peer.signing);
        signature.update(data);
        return signature.verify(signed);
    }
}
