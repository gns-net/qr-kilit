package com.turgay.qrkilit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Saf Java kripto yardımcıları (Android'e bağımlı değil, test edilebilir).
 *
 * Kilit açma kodu = HMAC-SHA256(gizli anahtar, "QRK1|" + cihazId + "|" + nonce)
 * sonucundan HOTP tarzı kırpma ile 6 hane. iPhone anahtar sayfası aynısını hesaplar.
 */
public final class Crypto {
    private static final SecureRandom RNG = new SecureRandom();
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private Crypto() {}

    public static byte[] randomBytes(int n) {
        byte[] b = new byte[n];
        RNG.nextBytes(b);
        return b;
    }

    public static String hex(byte[] b) {
        char[] out = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) {
            out[i * 2] = HEX[(b[i] >> 4) & 0xF];
            out[i * 2 + 1] = HEX[b[i] & 0xF];
        }
        return new String(out);
    }

    public static String randomHex(int bytes) {
        return hex(randomBytes(bytes));
    }

    public static String b64url(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    public static byte[] fromB64url(String s) {
        return Base64.getUrlDecoder().decode(s);
    }

    /** 6 haneli kilit açma kodu. */
    public static String unlockCode(byte[] secret, String deviceId, String nonce) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] h = mac.doFinal(("QRK1|" + deviceId + "|" + nonce).getBytes(StandardCharsets.UTF_8));
            int off = h[h.length - 1] & 0x0F;
            int bin = ((h[off] & 0x7F) << 24)
                    | ((h[off + 1] & 0xFF) << 16)
                    | ((h[off + 2] & 0xFF) << 8)
                    | (h[off + 3] & 0xFF);
            int code = bin % 1_000_000;
            return String.format(java.util.Locale.US, "%06d", code);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean safeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    /** 12 haneli kurtarma kodu üretir. */
    public static String newRecoveryCode() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) sb.append(RNG.nextInt(10));
        return sb.toString();
    }

    public static String hashRecovery(String code, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(code.toCharArray(), salt, 20000, 256);
            SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            return b64url(f.generateSecret(spec).getEncoded());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Kullanıcının yazdığı metinden yalnızca rakamları alır. */
    public static String digitsOnly(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) if (c >= '0' && c <= '9') sb.append(c);
        return sb.toString();
    }

    /** "ABCD1234EF567890" -> "ABCD-1234-EF56-7890" */
    public static String groupHex(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(s.charAt(i));
        }
        return sb.toString();
    }
}
