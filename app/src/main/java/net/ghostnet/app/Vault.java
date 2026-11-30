package net.ghostnet.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import net.ghostnet.core.Identity;
import net.ghostnet.core.Wire;

final class Vault {
    private static final String ALIAS = "ghostnet.local.v1";
    private final SecretKey key;
    private final SharedPreferences prefs;

    Vault(Context context) throws GeneralSecurityException, IOException {
        prefs = context.getSharedPreferences("ghostnet", Context.MODE_PRIVATE);
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        SecretKey stored = (SecretKey) keys.getKey(ALIAS, null);
        if (stored == null) {
            if (prefs.contains("identity")) throw new GeneralSecurityException("Local vault key is missing");
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            stored = generator.generateKey();
        }
        key = stored;
    }

    byte[] seal(String scope, byte[] plain) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        byte[] nonce = cipher.getIV();
        if (nonce.length != 12) throw new GeneralSecurityException("Unexpected vault nonce");
        byte[] encrypted = cipher.doFinal(plain);
        return ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array();
    }

    byte[] open(String scope, byte[] blob) throws GeneralSecurityException {
        if (blob.length < 28) throw new GeneralSecurityException("Invalid vault entry");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, blob, 0, 12));
        cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(blob, 12, blob.length - 12);
    }

    synchronized Identity identity(String requestedName) throws GeneralSecurityException, IOException {
        String stored = prefs.getString("identity", "");
        String name = prefs.getString("name", "");
        if (stored.isEmpty() && requestedName == null) return null;
        KeyPair rsa, ec;
        if (stored.isEmpty()) {
            rsa = Identity.encryptionKeys();
            ec = Identity.signingKeys();
        } else {
            DataInputStream in = Wire.decode(open("identity", Base64.getDecoder().decode(stored)));
            rsa = readKeys(in, "RSA");
            ec = readKeys(in, "EC");
            Wire.end(in);
        }
        Identity identity = new Identity(requestedName == null ? name : requestedName, rsa, ec);
        if (requestedName != null) {
            byte[] encoded = Wire.encode(out -> {
                Wire.bytes(out, rsa.getPublic().getEncoded(), 1024);
                Wire.bytes(out, rsa.getPrivate().getEncoded(), 2048);
                Wire.bytes(out, ec.getPublic().getEncoded(), 1024);
                Wire.bytes(out, ec.getPrivate().getEncoded(), 2048);
            });
            String encrypted = Base64.getEncoder().encodeToString(seal("identity", encoded));
            if (!prefs.edit().putString("identity", encrypted).putString("name", identity.peer.name).commit()) {
                throw new IOException("Could not save identity");
            }
        }
        return identity;
    }

    private KeyPair readKeys(DataInputStream in, String type) throws IOException, GeneralSecurityException {
        KeyFactory keys = KeyFactory.getInstance(type);
        PublicKey pub = keys.generatePublic(new X509EncodedKeySpec(Wire.bytes(in, 1024)));
        return new KeyPair(pub, keys.generatePrivate(new PKCS8EncodedKeySpec(Wire.bytes(in, 2048))));
    }
}
