package com.turgay.qrkilit;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.telecom.TelecomManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Ön plana gelen uygulamayı izler; kilitliyse kilit ekranını açar.
 * Ekran içeriğini OKUMAZ, sadece hangi uygulamanın açıldığını görür.
 */
public class LockAccessibilityService extends AccessibilityService {

    private final Map<String, Boolean> launchableCache = new HashMap<>();
    private Set<String> ignored = new HashSet<>();
    private Set<String> phoneAllowed = new HashSet<>();
    private String homePackage;

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            Store s = Store.get(context);
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                LockState.lockAll();
                if (s.isPaired() && s.lockPhone()) LockState.phoneLocked = true;
            } else if (Intent.ACTION_USER_PRESENT.equals(a)) {
                if (s.isPaired() && s.lockPhone() && LockState.phoneLocked) {
                    showLock(null, LockActivity.MODE_PHONE);
                }
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        refreshLists();
        Store s = Store.get(this);
        if (s.isPaired() && s.lockPhone()) LockState.phoneLocked = true;

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, f, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(screenReceiver, f);
        }
    }

    @Override
    public void onDestroy() {
        try { unregisterReceiver(screenReceiver); } catch (Exception ignore) {}
        super.onDestroy();
    }

    private void refreshLists() {
        Set<String> ig = new HashSet<>();
        ig.add(getPackageName());
        ig.add("android");
        ig.add("com.android.systemui");
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            for (InputMethodInfo i : imm.getEnabledInputMethodList()) ig.add(i.getPackageName());
        } catch (Exception ignore) {}
        ignored = ig;

        Set<String> pa = new HashSet<>();
        pa.add("com.android.server.telecom");
        pa.add("com.android.phone");
        pa.add("com.android.emergency");
        pa.add("com.google.android.dialer");
        pa.add("com.samsung.android.incallui");
        try {
            TelecomManager tm = (TelecomManager) getSystemService(TELECOM_SERVICE);
            String d = tm.getDefaultDialerPackage();
            if (d != null) pa.add(d);
        } catch (Exception ignore) {}
        phoneAllowed = pa;

        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            homePackage = ri != null && ri.activityInfo != null ? ri.activityInfo.packageName : null;
        } catch (Exception ignore) {}
    }

    private boolean isLaunchable(String pkg) {
        if (pkg.equals(homePackage)) return true;
        Boolean b = launchableCache.get(pkg);
        if (b == null) {
            b = getPackageManager().getLaunchIntentForPackage(pkg) != null;
            launchableCache.put(pkg, b);
        }
        return b;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence cs = event.getPackageName();
        if (cs == null) return;
        String pkg = cs.toString();

        Store s = Store.get(this);
        if (!s.isPaired()) return;
        if (ignored.contains(pkg)) return;

        // 1) Telefon kilidi
        if (LockState.phoneLocked && s.lockPhone()) {
            if (!phoneAllowed.contains(pkg)) showLock(null, LockActivity.MODE_PHONE);
            return;
        }

        // 2) Uygulama kilidi
        Set<String> locked = s.lockedApps();
        boolean isLocked = locked.contains(pkg);
        if (s.relockOnExit() && (isLocked || isLaunchable(pkg))) {
            LockState.retainOnly(pkg);
        }
        if (isLocked && !LockState.isUnlocked(pkg)) {
            showLock(pkg, LockActivity.MODE_APP);
        }
    }

    private void showLock(String pkg, String mode) {
        Intent i = new Intent(this, LockActivity.class);
        i.putExtra(LockActivity.EXTRA_MODE, mode);
        if (pkg != null) i.putExtra(LockActivity.EXTRA_PKG, pkg);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(i);
    }

    @Override
    public void onInterrupt() {}
}
