package com.turgay.qrkilit;

import android.os.SystemClock;

import java.util.HashSet;
import java.util.Set;

/** Bellekteki anlık kilit durumu (uygulama süreci kapanırsa her şey yeniden kilitlenir). */
public final class LockState {
    private LockState() {}

    private static final Set<String> unlocked = new HashSet<>();
    /** "Telefon açılışında kilitle" açıksa, ekran kapanınca true olur. */
    public static volatile boolean phoneLocked = false;
    /** QR Kilit ayar ekranının açık kalabileceği son an (elapsedRealtime). */
    private static volatile long settingsUntil = 0;

    public static synchronized boolean isUnlocked(String pkg) {
        return unlocked.contains(pkg);
    }

    public static synchronized void markUnlocked(String pkg) {
        if (pkg != null) unlocked.add(pkg);
    }

    /** Ön plandaki uygulama değişince: sadece bu paket açık kalsın. */
    public static synchronized void retainOnly(String pkg) {
        boolean had = unlocked.contains(pkg);
        unlocked.clear();
        if (had) unlocked.add(pkg);
    }

    public static synchronized void lockAll() {
        unlocked.clear();
        settingsUntil = 0;
    }

    public static boolean settingsUnlocked() {
        return SystemClock.elapsedRealtime() < settingsUntil;
    }

    /** Ayar ekranını 5 dakikalığına açık tutar (ekran kapanınca biter). */
    public static void unlockSettings() {
        settingsUntil = SystemClock.elapsedRealtime() + 5 * 60_000L;
    }
}
