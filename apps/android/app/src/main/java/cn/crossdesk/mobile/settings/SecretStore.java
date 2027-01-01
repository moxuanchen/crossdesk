package cn.crossdesk.mobile.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Server-scoped credentials encrypted with a non-exportable Android Keystore key. */
public final class SecretStore {
    private static final String ALIAS = "crossdesk.signaling.v1";
    private final SharedPreferences preferences;
    private volatile SecretKey cachedKey;
    public SecretStore(Context context) { preferences = context.getSharedPreferences("identities", Context.MODE_PRIVATE); }
    private synchronized SecretKey key(boolean forceReload) throws Exception {
        if (!forceReload && cachedKey != null) return cachedKey;
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            generator.generateKey();
        }
        SecretKey loaded = (SecretKey) store.getKey(ALIAS, null);
        cachedKey = loaded;
        return loaded;
    }
    public String get(String scope) throws Exception {
        String stored = preferences.getString(scope, "");
        if (stored.isEmpty()) return "";
        String[] parts = stored.split(":", 2);
        if (parts.length != 2) throw new IllegalStateException("Invalid credential record");
        byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
        byte[] payload = Base64.decode(parts[1], Base64.NO_WRAP);
        byte[] aad = scope.getBytes(StandardCharsets.UTF_8);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, iv));
            cipher.updateAAD(aad);
            return new String(cipher.doFinal(payload), StandardCharsets.UTF_8);
        } catch (java.security.GeneralSecurityException retry) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(true), new GCMParameterSpec(128, iv));
            cipher.updateAAD(aad);
            return new String(cipher.doFinal(payload), StandardCharsets.UTF_8);
        }
    }
    public boolean contains(String scope) { return preferences.contains(scope); }
    public void remove(String scope) { preferences.edit().remove(scope).apply(); }
    public void put(String scope, String credential) throws Exception {
        byte[] aad = scope.getBytes(StandardCharsets.UTF_8);
        byte[] plain = credential.getBytes(StandardCharsets.UTF_8);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        try {
            cipher.init(Cipher.ENCRYPT_MODE, key(false));
        } catch (java.security.GeneralSecurityException retry) {
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
        }
        cipher.updateAAD(aad);
        String value = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":" +
                Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP);
        if (!preferences.edit().putString(scope, value).commit()) throw new IllegalStateException("Credential save failed");
    }
}
