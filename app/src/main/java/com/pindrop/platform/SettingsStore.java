package com.pindrop.platform;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Device-local preferences; client tokens use a non-exportable Android Keystore key. */
public final class SettingsStore {
    private static final String KEY_ALIAS = "pindrop_mapillary_client_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private final SharedPreferences preferences;

    public SettingsStore(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences("pindrop_settings", Context.MODE_PRIVATE);
    }

    public GameSettings loadSettings() {
        GameMode mode;
        try { mode = GameMode.valueOf(preferences.getString("mode", GameMode.WORLD.name())); }
        catch (IllegalArgumentException | NullPointerException ignored) { mode = GameMode.WORLD; }
        return new GameSettings(
                Math.max(1, Math.min(20, preferences.getInt("rounds", 5))),
                Math.max(0, Math.min(600, preferences.getInt("time_limit_seconds", 60))),
                mode, preferences.getBoolean("panorama", false), preferences.getBoolean("practice", true));
    }

    public void saveSettings(GameSettings settings) {
        preferences.edit().putInt("rounds", settings.rounds)
                .putInt("time_limit_seconds", settings.timeLimitSeconds)
                .putString("mode", settings.mode.name()).putBoolean("panorama", settings.panorama)
                .putBoolean("practice", settings.practice).apply();
    }

    public String loadToken() {
        String encoded = preferences.getString("token_ciphertext", null);
        String encodedIv = preferences.getString("token_iv", null);
        if (encoded == null || encodedIv == null) return "";
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, Base64.decode(encodedIv, Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // Reinstallation, an invalidated key, or corrupt data must not crash the home screen.
            return "";
        }
    }

    public void saveToken(String token) {
        String trimmed = token == null ? "" : token.trim();
        if (trimmed.isEmpty()) {
            preferences.edit().remove("token_ciphertext").remove("token_iv").apply();
            return;
        }
        if (trimmed.length() > 4096) throw new IllegalArgumentException("The client token is too long. Paste only the Mapillary client access token.");
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] encrypted = cipher.doFinal(trimmed.getBytes(StandardCharsets.UTF_8));
            preferences.edit().putString("token_ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString("token_iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)).apply();
        } catch (Exception ignored) {
            // Provider exception messages must never disclose credentials to logs or the UI.
            throw new IllegalStateException("This device could not securely save the token. Please try again.");
        }
    }

    public int getBestScore() { return preferences.getInt("best_score", 0); }
    public void setBestScore(int value) { preferences.edit().putInt("best_score", Math.max(0, value)).apply(); }
    public void recordScore(int score) { if (score > getBestScore()) setBestScore(score); }

    private static synchronized SecretKey secretKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing = store.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
}
