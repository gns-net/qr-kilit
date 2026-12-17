package com.turgay.qrkilit;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.security.KeyStore;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Ayarların ve gizli anahtarın saklandığı yer.
 * Gizli anahtar, Android Keystore'daki (dışarı çıkarılamayan) bir AES anahtarıyla şifrelenir.
 */
public final class Store {
    private static final String PREFS = "qrk";
    private static final String KS_ALIAS = "qrk_master";
    private static Store instance;

    private final SharedPreferences p;
    private byte[] secretCache;

    private Store(Context c) {
        p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c);
        return instance;
    }

    // ---------------- Eşleştirme ----------------

    public boolean isPaired() {
        return p.getBoolean("paired", false) && p.getString("secret", null) != null;
    }

    public String deviceId() {
        return p.getString("deviceId", null);
    }

    public synchronized byte[] secret() {
        if (secretCache == null) {
            String enc = p.getString("secret", null);
            if (enc == null) return null;
            secretCache = decrypt(Crypto.fromB64url(enc));
        }
        return secretCache;
    }

    /** Eşleştirme doğrulandıktan sonra çağrılır. */
    public synchronized void savePairing(String deviceId, byte[] secret, String recoveryCode) {
        byte[] salt = Crypto.randomBytes(16);
        p.edit()
                .putString("deviceId", deviceId)
                .putString("secret", Crypto.b64url(encrypt(secret)))
                .putString("recSalt", Crypto.b64url(salt))
                .putString("recHash", Crypto.hashRecovery(recoveryCode, salt))
                .putBoolean("paired", true)
                .putInt("fails", 0)
                .putLong("lockoutUntil", 0)
                .commit();
        secretCache = Arrays.copyOf(secret, secret.length);
    }

    public boolean checkRecovery(String code) {
        String salt = p.getString("recSalt", null);
        String hash = p.getString("recHash", null);
        if (salt == null || hash == null) return false;
        return Crypto.safeEquals(hash, Crypto.hashRecovery(code, Crypto.fromB64url(salt)));
    }

    // ---------------- Kilitli uygulamalar ve ayarlar ----------------

    public Set<String> lockedApps() {
        return new HashSet<>(p.getStringSet("locked", new HashSet<String>()));
    }

    public void setLockedApps(Set<String> apps) {
        p.edit().putStringSet("locked", new HashSet<>(apps)).apply();
    }

    public boolean lockPhone() {
        return p.getBoolean("lockPhone", false);
    }

    public void setLockPhone(boolean v) {
        p.edit().putBoolean("lockPhone", v).apply();
    }

    /** true: uygulamadan çıkınca hemen kilitlenir. false: ekran kapanınca kilitlenir. */
    public boolean relockOnExit() {
        return p.getBoolean("relockOnExit", true);
    }

    public void setRelockOnExit(boolean v) {
        p.edit().putBoolean("relockOnExit", v).apply();
    }

    // ---------------- Yanlış deneme sınırı ----------------

    public long lockoutRemainingMs() {
        long until = p.getLong("lockoutUntil", 0);
        long now = System.currentTimeMillis();
        // Saat geri alınırsa bekleme süresi uzamasın diye üst sınır 15 dk
        long rem = until - now;
        if (rem > 15 * 60_000L) rem = 15 * 60_000L;
        return Math.max(0, rem);
    }

    public void registerFail() {
        int fails = p.getInt("fails", 0) + 1;
        long until = 0;
        if (fails >= 5) {
            long wait = 30_000L << Math.min(fails - 5, 5); // 30sn, 1dk, 2dk, ... en fazla 16dk
            until = System.currentTimeMillis() + Math.min(wait, 15 * 60_000L);
        }
        p.edit().putInt("fails", fails).putLong("lockoutUntil", until).commit();
    }

    public void registerSuccess() {
        p.edit().putInt("fails", 0).putLong("lockoutUntil", 0).apply();
    }

    // ---------------- Keystore şifreleme ----------------

    private static SecretKey masterKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KS_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(KS_ALIAS, null)).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(KS_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private static byte[] encrypt(byte[] plain) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, masterKey());
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(plain);
            byte[] out = new byte[1 + iv.length + ct.length];
            out[0] = (byte) iv.length;
            System.arraycopy(iv, 0, out, 1, iv.length);
            System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Şifreleme hatası", e);
        }
    }

    private static byte[] decrypt(byte[] data) {
        try {
            int ivLen = data[0];
            byte[] iv = Arrays.copyOfRange(data, 1, 1 + ivLen);
            byte[] ct = Arrays.copyOfRange(data, 1 + ivLen, data.length);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, masterKey(), new GCMParameterSpec(128, iv));
            return c.doFinal(ct);
        } catch (Exception e) {
            throw new IllegalStateException("Şifre çözme hatası", e);
        }
    }
}
