package local.lanshare;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Map;
import java.util.TreeMap;

/** The private key never leaves the Android Keystore. Uninstalling the app removes it. */
final class KnownPhones implements Identity {
    private static final String STORE = "AndroidKeyStore", ALIAS = "identity";

    private final SharedPreferences known;
    private final PrivateKey secret;
    private final byte[] key;

    KnownPhones(Context context) {
        known = context.getSharedPreferences("known", Context.MODE_PRIVATE);
        try {
            KeyStore store = KeyStore.getInstance(STORE);
            store.load(null);
            if (!store.containsAlias(ALIAS)) {
                KeyPairGenerator generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE);
                generator.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256).build());
                generator.generateKeyPair();
            }
            secret = (PrivateKey) store.getKey(ALIAS, null);
            key = store.getCertificate(ALIAS).getPublicKey().getEncoded();
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("No key for this phone", e);
        }
    }

    @Override
    public byte[] key() {
        return key;
    }

    @Override
    public byte[] sign(byte[] data) throws IOException {
        try {
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initSign(secret);
            signature.update(data);
            return signature.sign();
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    @Override
    public boolean knows(byte[] key) {
        return known.contains(Channel.fingerprint(key));
    }

    @Override
    public void trust(byte[] key, String name) {
        known.edit().putString(Channel.fingerprint(key), name).apply();
    }

    @Override
    public boolean usesName(String name) {
        return known.getAll().containsValue(name);
    }

    /** For the list only. A transfer checks the whole key. */
    boolean knows(Peer peer) {
        String start = String.format("%016x", peer.id);
        for (String fingerprint : known.getAll().keySet()) if (fingerprint.startsWith(start)) return true;
        return false;
    }

    /** Fingerprints and names. */
    Map<String, String> all() {
        Map<String, String> all = new TreeMap<>();
        for (Map.Entry<String, ?> entry : known.getAll().entrySet()) all.put(entry.getKey(), (String) entry.getValue());
        return all;
    }

    void forget(String fingerprint) {
        known.edit().remove(fingerprint).apply();
    }
}
