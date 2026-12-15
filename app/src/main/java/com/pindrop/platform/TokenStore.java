package com.pindrop.platform;

import com.pindrop.data.PhotoRepository;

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

/** Stores the Mapillary client token encrypted with a non-exportable Android Keystore key. */
public final class TokenStore {
    private static final String KEY_ALIAS = "pindrop_mapillary_client_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private final SharedPreferences preferences;

    /*
     * Reuses the existing "pindrop_settings" SharedPreferences file and keys so migrating
     * crypto out of SettingsStore preserves any token already saved on the device.
     *
     * Connects to: SettingsStore and GameViewModel constructor.
     */
    public TokenStore(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences("pindrop_settings", Context.MODE_PRIVATE);
    }

    /*
     * Decrypts the stored token with AES-GCM and returns "" on any keystore or corruption
     * error so an invalidated key or app reinstall never crashes the Home screen.
     *
     * Connects to: secretKey() and GameViewModel.token().
     */
    public String loadToken() {
        String encoded = preferences.getString("token_ciphertext", null);
        String encodedIv = preferences.getString("token_iv", null);
        if (encoded == null || encodedIv == null) return "";
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, Base64.decode(encodedIv, Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "";
        }
    }

    /*
     * Encrypts non-empty tokens with a fresh randomized IV (or removes stored keys when
     * cleared), rejects oversized or non-ASCII/whitespace tokens up front via
     * PhotoRepository.isValidToken(), and wraps provider exceptions in a generic message so
     * raw crypto errors can never leak credentials into logs or the UI.
     *
     * Connects to: secretKey(), PhotoRepository.isValidToken(), and GameViewModel.saveSettings().
     */
    public void saveToken(String token) {
        String trimmed = token == null ? "" : token.trim();
        if (trimmed.isEmpty()) {
            preferences.edit().remove("token_ciphertext").remove("token_iv").apply();
            return;
        }
        if (trimmed.length() > 4096) {
            throw new IllegalArgumentException("The client token is too long. Paste only the Mapillary client access token.");
        }
        if (!PhotoRepository.isValidToken(trimmed)) {
            throw new IllegalArgumentException("The client token contains invalid characters or spaces. Paste only the Mapillary client access token.");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] encrypted = cipher.doFinal(trimmed.getBytes(StandardCharsets.UTF_8));
            preferences.edit()
                    .putString("token_ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString("token_iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                    .apply();
        } catch (Exception ignored) {
            throw new IllegalStateException("This device could not securely save the token. Please try again.");
        }
    }

    /*
     * Synchronized lazy-init of the hardware-backed AES-GCM key so concurrent calls never
     * race to generate duplicate keys under the same alias.
     *
     * Connects to: loadToken() and saveToken().
     */
    private static synchronized SecretKey secretKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing = store.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }
}