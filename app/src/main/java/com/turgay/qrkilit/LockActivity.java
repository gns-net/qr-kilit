package com.turgay.qrkilit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Kilit ekranı: bir "meydan okuma" QR'ı gösterir. iPhone'daki QR Anahtar bunu okutup
 * 6 haneli kod üretir; kod doğruysa kilit açılır. Her QR tek kullanımlıktır.
 */
public class LockActivity extends Activity {
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_PKG = "pkg";
    public static final String MODE_APP = "app";
    public static final String MODE_PHONE = "phone";
    public static final String MODE_SETTINGS = "settings";

    private static final long CHALLENGE_TTL_MS = 5 * 60_000L;

    private String mode = MODE_APP;
    private String pkg;
    private String nonce;
    private long nonceAt;

    private TextView title, backup, error;
    private ImageView qr;
    private EditText input;
    private Button unlockBtn;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean checking = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nonce == null || SystemClock.elapsedRealtime() - nonceAt > CHALLENGE_TTL_MS) newChallenge();
        tickLockout();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacksAndMessages(null);
    }

    private void buildUi() {
        int white = Color.WHITE, gray = 0xFFB0B0B0;
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF121212);
        sv.setFillViewport(true);
        LinearLayout col = Ui.column(this, 24);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        sv.addView(col);

        title = Ui.text(this, "", 22, white, true);
        title.setGravity(Gravity.CENTER);
        col.addView(title, Ui.lp(this, 8));

        TextView hint = Ui.text(this,
                "iPhone'unda \"QR Anahtar\" uygulamasını aç, \"Tara\"ya bas ve bu QR'ı okut. Ekranda çıkan 6 haneli kodu aşağıya yaz.",
                15, gray, false);
        hint.setGravity(Gravity.CENTER);
        col.addView(hint, Ui.lp(this, 8));

        qr = new ImageView(this);
        qr.setBackgroundColor(Color.WHITE);
        int size = Math.min(Ui.dp(this, 280), (int) (getResources().getDisplayMetrics().widthPixels * 0.75));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(size, size);
        qlp.topMargin = Ui.dp(this, 20);
        col.addView(qr, qlp);

        backup = Ui.text(this, "", 13, gray, false);
        backup.setGravity(Gravity.CENTER);
        backup.setTextIsSelectable(true);
        col.addView(backup, Ui.lp(this, 8));

        input = Ui.codeInput(this, 6, white, 0xFF666666, "000000");
        col.addView(input, Ui.lp(this, 16));
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                if (Crypto.digitsOnly(s.toString()).length() == 6) tryUnlock();
            }
        });

        error = Ui.text(this, "", 14, 0xFFFF6B6B, false);
        error.setGravity(Gravity.CENTER);
        col.addView(error, Ui.lp(this, 6));

        unlockBtn = Ui.button(this, "Kilidi Aç", Ui.ACCENT, white);
        unlockBtn.setOnClickListener(v -> tryUnlock());
        col.addView(unlockBtn, Ui.lp(this, 10));

        Button newQr = Ui.button(this, "Yeni QR oluştur", 0xFF2A2A2A, white);
        newQr.setOnClickListener(v -> { newChallenge(); error.setText(""); });
        col.addView(newQr, Ui.lp(this, 10));

        Button rec = Ui.button(this, "iPhone yanımda değil: kurtarma kodu", 0xFF2A2A2A, gray);
        rec.setOnClickListener(v -> askRecovery());
        col.addView(rec, Ui.lp(this, 10));

        Button home = Ui.button(this, "Vazgeç", 0x00000000, gray);
        home.setOnClickListener(v -> goHome());
        col.addView(home, Ui.lp(this, 6));

        setContentView(sv);
    }

    private void handleIntent(Intent i) {
        String newMode = i.getStringExtra(EXTRA_MODE);
        if (newMode == null) newMode = MODE_APP;
        String newPkg = i.getStringExtra(EXTRA_PKG);
        boolean changed = !newMode.equals(mode) || (newPkg == null ? pkg != null : !newPkg.equals(pkg));
        mode = newMode;
        pkg = newPkg;
        if (MODE_PHONE.equals(mode)) {
            title.setText("Telefon kilitli");
        } else if (MODE_SETTINGS.equals(mode)) {
            title.setText("QR Kilit ayarları");
        } else {
            title.setText("Kilitli: " + appLabel(pkg));
        }
        if (changed || nonce == null) newChallenge();
        input.setText("");
        error.setText("");
    }

    private String appLabel(String p) {
        if (p == null) return "";
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString();
        } catch (Exception e) {
            return p;
        }
    }

    private void newChallenge() {
        Store s = Store.get(this);
        nonce = Crypto.randomHex(8);
        nonceAt = SystemClock.elapsedRealtime();
        String payload = "QRK1:C:" + s.deviceId() + ":" + nonce;
        qr.setImageBitmap(QrUtil.make(payload, 600));
        backup.setText("Kamera çalışmazsa bu kodu iPhone'a elle yaz:\n" + Crypto.groupHex(nonce));
    }

    private boolean inLockout() {
        long rem = Store.get(this).lockoutRemainingMs();
        if (rem > 0) {
            error.setText("Çok fazla yanlış deneme. " + ((rem + 999) / 1000) + " sn bekle.");
            return true;
        }
        return false;
    }

    private void tickLockout() {
        handler.removeCallbacksAndMessages(null);
        boolean locked = inLockout();
        unlockBtn.setEnabled(!locked);
        input.setEnabled(!locked);
        if (locked) {
            handler.postDelayed(this::tickLockout, 1000);
        } else if (error.getText().toString().startsWith("Çok fazla")) {
            error.setText("");
        }
    }

    private void tryUnlock() {
        if (checking) return;
        if (inLockout()) { tickLockout(); return; }
        String code = Crypto.digitsOnly(input.getText().toString());
        if (code.length() != 6) {
            error.setText("6 haneli kodu yaz.");
            return;
        }
        if (nonce == null || SystemClock.elapsedRealtime() - nonceAt > CHALLENGE_TTL_MS) {
            newChallenge();
            input.setText("");
            error.setText("QR'ın süresi doldu. Yeni QR'ı okut.");
            return;
        }
        checking = true;
        Store s = Store.get(this);
        String expected = Crypto.unlockCode(s.secret(), s.deviceId(), nonce);
        if (Crypto.safeEquals(expected, code)) {
            s.registerSuccess();
            nonce = null; // tek kullanımlık
            checking = false;
            onUnlocked();
        } else {
            s.registerFail();
            checking = false;
            input.setText("");
            error.setText("Kod yanlış. iPhone'da bu ekrandaki QR'ı okuttuğundan emin ol.");
            tickLockout();
        }
    }

    private void askRecovery() {
        if (inLockout()) { tickLockout(); return; }
        final EditText e = Ui.codeInput(this, 12, Color.WHITE, 0xFF888888, "12 haneli kod");
        e.setTextSize(22);
        new AlertDialog.Builder(this)
                .setTitle("Kurtarma kodu")
                .setMessage("Kurulumda not ettiğin 12 haneli kurtarma kodunu yaz.")
                .setView(e)
                .setPositiveButton("Aç", (d, w) -> {
                    Store s = Store.get(this);
                    if (inLockout()) { tickLockout(); return; }
                    if (s.checkRecovery(Crypto.digitsOnly(e.getText().toString()))) {
                        s.registerSuccess();
                        onUnlocked();
                    } else {
                        s.registerFail();
                        error.setText("Kurtarma kodu yanlış.");
                        tickLockout();
                    }
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void onUnlocked() {
        if (MODE_PHONE.equals(mode)) {
            LockState.phoneLocked = false;
        } else if (MODE_SETTINGS.equals(mode)) {
            LockState.unlockSettings();
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        } else {
            LockState.markUnlocked(pkg);
        }
        finish();
        overridePendingTransition(0, 0);
    }

    private void goHome() {
        Intent h = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(h);
        finish();
    }

    @Override
    public void onBackPressed() {
        goHome();
    }
}
