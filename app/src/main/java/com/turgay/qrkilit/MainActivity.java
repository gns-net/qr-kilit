package com.turgay.qrkilit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Kurulum (iPhone eşleştirme) ve ayarlar ekranı. */
public class MainActivity extends Activity {

    private static final int BG = 0xFFF5F5F5, FG = 0xFF1A1A1A, MUTED = 0xFF666666;

    // Eşleştirme sırasında geçici veriler (onaylanana kadar kaydedilmez)
    private String pendingDeviceId;
    private byte[] pendingSecret;
    private String pendingRecovery;
    private String pendingNonce;

    // Ana ekran
    private TextView a11yStatus, adminStatus;
    private Button a11yBtn, adminBtn;
    private final List<AppRow> rows = new ArrayList<>();
    private final Set<String> selected = new HashSet<>();
    private Button saveBtn;
    private LinearLayout listBox;
    private boolean showingMain = false;

    private static class AppRow {
        String pkg, label;
        Drawable icon;
        View view;
        CheckBox cb;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Store s = Store.get(this);
        if (!s.isPaired()) {
            if (pendingSecret == null) showIntro();
            return;
        }
        if (pendingSecret != null) return; // yeniden eşleştirme sürüyor
        if (!LockState.settingsUnlocked()) {
            showingMain = false;
            startActivity(new Intent(this, LockActivity.class)
                    .putExtra(LockActivity.EXTRA_MODE, LockActivity.MODE_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        LockState.unlockSettings(); // açık kaldıkça süreyi uzat
        if (!showingMain) showMain();
        else refreshStatus();
    }

    // =====================================================================
    // EŞLEŞTİRME
    // =====================================================================

    private LinearLayout page(String titleText) {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout col = Ui.column(this, 24);
        sv.addView(col);
        TextView t = Ui.text(this, titleText, 24, FG, true);
        col.addView(t, Ui.lp(this, 8));
        setContentView(sv);
        return col;
    }

    private void showIntro() {
        showingMain = false;
        LinearLayout col = page("QR Kilit kurulumu");
        col.addView(Ui.text(this,
                "Bu uygulama seçtiğin uygulamaları kilitler. Kilidi sadece eşleştirdiğin iPhone açabilir.\n\n"
                        + "Başlamadan önce iPhone'unda \"QR Anahtar\" web uygulamasını Ana Ekrana eklemiş ol "
                        + "(kurulum rehberinde anlatılıyor).\n\n"
                        + "Adımlar:\n1) iPhone ile eşleştirme QR'ını okut\n2) Bir deneme yap\n3) Kurtarma kodunu kağıda yaz",
                16, FG, false), Ui.lp(this, 12));
        Button start = Ui.button(this, "Başla", Ui.ACCENT, Color.WHITE);
        start.setOnClickListener(v -> startPairing());
        col.addView(start, Ui.lp(this, 24));
    }

    private void startPairing() {
        pendingDeviceId = Crypto.randomHex(8);
        pendingSecret = Crypto.randomBytes(32);
        pendingRecovery = Crypto.newRecoveryCode();
        showPairQr();
    }

    private void showPairQr() {
        LinearLayout col = page("1) iPhone ile eşleştir");
        col.addView(Ui.text(this,
                "iPhone'unda Ana Ekrandaki \"QR Anahtar\"ı aç → \"Tara\"ya bas → bu QR'ı okut → \"Eşleştir\"e bas.\n\n"
                        + "Önemli: iPhone'un normal kamerasıyla değil, QR Anahtar'ın içindeki \"Tara\" ile okut. "
                        + "Bu QR gizli anahtarı içerir; kimse görmeden yap.",
                15, FG, false), Ui.lp(this, 12));

        String model = (Build.MANUFACTURER + " " + Build.MODEL).replace(":", " ").trim();
        String payload = "QRK1:P:" + pendingDeviceId + ":" + Crypto.b64url(pendingSecret) + ":" + model;
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(QrUtil.make(payload, 700));
        qr.setBackgroundColor(Color.WHITE);
        int size = Math.min(Ui.dp(this, 300), (int) (getResources().getDisplayMetrics().widthPixels * 0.8));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(size, size);
        qlp.topMargin = Ui.dp(this, 16);
        qlp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(qr, qlp);

        Button next = Ui.button(this, "Okuttum, devam", Ui.ACCENT, Color.WHITE);
        next.setOnClickListener(v -> showPairTest());
        col.addView(next, Ui.lp(this, 20));
        Button cancel = Ui.button(this, "İptal", 0xFFE0E0E0, FG);
        cancel.setOnClickListener(v -> cancelPairing());
        col.addView(cancel, Ui.lp(this, 10));
    }

    private void showPairTest() {
        LinearLayout col = page("2) Deneme");
        col.addView(Ui.text(this,
                "Şimdi QR Anahtar'da tekrar \"Tara\"ya bas ve bu QR'ı okut. iPhone'da çıkan 6 haneli kodu aşağı yaz.",
                15, FG, false), Ui.lp(this, 12));

        pendingNonce = Crypto.randomHex(8);
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(QrUtil.make("QRK1:C:" + pendingDeviceId + ":" + pendingNonce, 600));
        qr.setBackgroundColor(Color.WHITE);
        int size = Math.min(Ui.dp(this, 260), (int) (getResources().getDisplayMetrics().widthPixels * 0.7));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(size, size);
        qlp.topMargin = Ui.dp(this, 16);
        qlp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(qr, qlp);

        TextView backup = Ui.text(this, "Kamera çalışmazsa elle yaz: " + Crypto.groupHex(pendingNonce), 13, MUTED, false);
        backup.setGravity(Gravity.CENTER);
        backup.setTextIsSelectable(true);
        col.addView(backup, Ui.lp(this, 6));

        final EditText input = Ui.codeInput(this, 6, FG, 0xFFAAAAAA, "000000");
        col.addView(input, Ui.lp(this, 12));
        final TextView err = Ui.text(this, "", 14, Ui.DANGER, false);
        err.setGravity(Gravity.CENTER);
        col.addView(err, Ui.lp(this, 4));

        Button ok = Ui.button(this, "Kontrol et", Ui.ACCENT, Color.WHITE);
        ok.setOnClickListener(v -> {
            String code = Crypto.digitsOnly(input.getText().toString());
            String expected = Crypto.unlockCode(pendingSecret, pendingDeviceId, pendingNonce);
            if (code.length() == 6 && Crypto.safeEquals(code, expected)) {
                showRecovery();
            } else {
                err.setText("Kod tutmadı. Önce eşleştirme QR'ını okuttuğundan emin ol, sonra bu QR'ı okut.");
                input.setText("");
            }
        });
        col.addView(ok, Ui.lp(this, 12));
        Button back = Ui.button(this, "Geri: eşleştirme QR'ı", 0xFFE0E0E0, FG);
        back.setOnClickListener(v -> showPairQr());
        col.addView(back, Ui.lp(this, 10));
    }

    private void showRecovery() {
        LinearLayout col = page("3) Kurtarma kodu");
        col.addView(Ui.text(this,
                "Eşleştirme çalışıyor.\n\nAşağıdaki kodu KAĞIDA yaz ve güvenli bir yerde sakla. "
                        + "iPhone'unu kaybedersen ya da QR Anahtar silinirse kilidi açmanın tek yolu bu kod. "
                        + "Bu kod bir daha gösterilmeyecek.",
                15, FG, false), Ui.lp(this, 12));

        String r = pendingRecovery;
        TextView code = Ui.text(this, r.substring(0, 4) + " " + r.substring(4, 8) + " " + r.substring(8), 32, FG, true);
        code.setGravity(Gravity.CENTER);
        code.setLetterSpacing(0.1f);
        col.addView(code, Ui.lp(this, 24));

        final CheckBox cb = new CheckBox(this);
        cb.setText("Kodu kağıda yazdım");
        cb.setTextColor(FG);
        col.addView(cb, Ui.lp(this, 24));

        Button done = Ui.button(this, "Kurulumu bitir", Ui.ACCENT, Color.WHITE);
        done.setOnClickListener(v -> {
            if (!cb.isChecked()) {
                Toast.makeText(this, "Önce kodu yazıp kutuyu işaretle.", Toast.LENGTH_SHORT).show();
                return;
            }
            Store.get(this).savePairing(pendingDeviceId, pendingSecret, pendingRecovery);
            clearPending();
            LockState.unlockSettings();
            showMain();
        });
        col.addView(done, Ui.lp(this, 12));
    }

    private void cancelPairing() {
        clearPending();
        if (Store.get(this).isPaired()) showMain();
        else showIntro();
    }

    private void clearPending() {
        pendingDeviceId = null;
        pendingSecret = null;
        pendingRecovery = null;
        pendingNonce = null;
    }

    // =====================================================================
    // ANA EKRAN
    // =====================================================================

    private void showMain() {
        showingMain = true;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Store s = Store.get(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = Ui.column(this, 20);
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        col.addView(Ui.text(this, "QR Kilit", 26, FG, true));

        // --- İzinler ---
        col.addView(section("1. Gerekli izinler"), Ui.lp(this, 18));

        a11yStatus = Ui.text(this, "", 15, FG, false);
        col.addView(a11yStatus, Ui.lp(this, 8));
        a11yBtn = Ui.button(this, "Erişilebilirlik ayarını aç", Ui.ACCENT, Color.WHITE);
        a11yBtn.setOnClickListener(v -> openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        col.addView(a11yBtn, Ui.lp(this, 6));
        col.addView(Ui.text(this,
                "Listede \"QR Kilit\"i bulup aç. Gri/kapalı görünüyorsa: aşağıdaki butonla Uygulama bilgisine git → "
                        + "sağ üstteki ⋮ menüsü → \"Kısıtlanmış ayarlara izin ver\". Sonra tekrar dene.",
                13, MUTED, false), Ui.lp(this, 6));
        Button info = Ui.button(this, "Uygulama bilgisi (kısıtlı ayarlar)", 0xFFE0E0E0, FG);
        info.setOnClickListener(v -> openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));
        col.addView(info, Ui.lp(this, 6));

        adminStatus = Ui.text(this, "", 15, FG, false);
        col.addView(adminStatus, Ui.lp(this, 16));
        adminBtn = Ui.button(this, "Kaldırma korumasını aç", Ui.ACCENT, Color.WHITE);
        adminBtn.setOnClickListener(v -> {
            Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            i.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, new ComponentName(this, AdminReceiver.class));
            i.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "QR Kilit'in izinsiz kaldırılmasını zorlaştırır.");
            openSettings(i);
        });
        col.addView(adminBtn, Ui.lp(this, 6));

        // --- Seçenekler ---
        col.addView(section("2. Seçenekler"), Ui.lp(this, 22));
        CheckBox phone = new CheckBox(this);
        phone.setText("Telefon açılışında da kilitle (ekran kilidini geçince QR ister)");
        phone.setTextColor(FG);
        phone.setChecked(s.lockPhone());
        phone.setOnCheckedChangeListener((b, c) -> Store.get(this).setLockPhone(c));
        col.addView(phone, Ui.lp(this, 6));

        CheckBox exit = new CheckBox(this);
        exit.setText("Uygulamadan çıkınca hemen yeniden kilitle (kapalıysa: ekran kapanınca kilitlenir)");
        exit.setTextColor(FG);
        exit.setChecked(s.relockOnExit());
        exit.setOnCheckedChangeListener((b, c) -> Store.get(this).setRelockOnExit(c));
        col.addView(exit, Ui.lp(this, 6));

        // --- Uygulamalar ---
        col.addView(section("3. Kilitlenecek uygulamalar"), Ui.lp(this, 22));
        col.addView(Ui.text(this,
                "Önerilir: \"Ayarlar\" ve \"Play Store\"u da kilitle. Böylece kimse QR Kilit'i kapatamaz veya kaldıramaz.",
                13, MUTED, false), Ui.lp(this, 4));
        EditText search = new EditText(this);
        search.setHint("Uygulama ara…");
        search.setSingleLine(true);
        search.setTextColor(FG);
        col.addView(search, Ui.lp(this, 8));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence q, int a, int b, int c) {}
            public void onTextChanged(CharSequence q, int a, int b, int c) {}
            public void afterTextChanged(Editable q) { filter(q.toString()); }
        });

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(listBox, Ui.lp(this, 4));
        listBox.addView(Ui.text(this, "Uygulamalar yükleniyor…", 14, MUTED, false));

        // --- Diğer ---
        col.addView(section("Diğer"), Ui.lp(this, 22));
        Button repair = Ui.button(this, "iPhone'u yeniden eşleştir", 0xFFE0E0E0, FG);
        repair.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Yeniden eşleştir")
                .setMessage("Yeni bir anahtar ve yeni bir kurtarma kodu oluşturulur. Eski iPhone anahtarı artık çalışmaz. Devam?")
                .setPositiveButton("Devam", (d, w) -> startPairing())
                .setNegativeButton("İptal", null).show());
        col.addView(repair, Ui.lp(this, 8));

        // --- Alt bar ---
        saveBtn = Ui.button(this, "Seçilenleri kilitle", Ui.ACCENT, Color.WHITE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        int m = Ui.dp(this, 12);
        blp.setMargins(m, m, m, m);
        saveBtn.setOnClickListener(v -> confirmSave());
        root.addView(saveBtn, blp);

        setContentView(root);
        refreshStatus();
        loadApps();
    }

    private TextView section(String s) {
        return Ui.text(this, s, 18, FG, true);
    }

    private void refreshStatus() {
        if (a11yStatus == null) return;
        boolean a11y = isA11yEnabled();
        a11yStatus.setText(a11y ? "✅ Erişilebilirlik servisi: AÇIK" : "❌ Erişilebilirlik servisi: KAPALI (kilit çalışmaz)");
        a11yBtn.setText(a11y ? "Erişilebilirlik ayarları" : "Erişilebilirlik ayarını aç");

        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        boolean admin = dpm != null && dpm.isAdminActive(new ComponentName(this, AdminReceiver.class));
        adminStatus.setText(admin ? "✅ Kaldırma koruması: AÇIK" : "⚠️ Kaldırma koruması: KAPALI (isteğe bağlı)");
        adminBtn.setVisibility(admin ? View.GONE : View.VISIBLE);
    }

    private boolean isA11yEnabled() {
        ComponentName cn = new ComponentName(this, LockAccessibilityService.class);
        String en = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (en == null) return false;
        for (String part : en.split(":")) {
            ComponentName c = ComponentName.unflattenFromString(part);
            if (cn.equals(c)) return true;
        }
        return false;
    }

    /** Ayarlar kilitliyse bile, QR Kilit'ten açılan ayar sayfası tekrar QR istemesin. */
    private void openSettings(Intent i) {
        try {
            ResolveInfo ri = getPackageManager().resolveActivity(i, 0);
            if (ri != null && ri.activityInfo != null) LockState.markUnlocked(ri.activityInfo.packageName);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Ayar sayfası açılamadı.", Toast.LENGTH_SHORT).show();
        }
    }

    private void loadApps() {
        final PackageManager pm = getPackageManager();
        final Set<String> locked = Store.get(this).lockedApps();
        new Thread(() -> {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
            Set<String> seen = new HashSet<>();
            final List<AppRow> out = new ArrayList<>();
            for (ResolveInfo ri : list) {
                String p = ri.activityInfo.packageName;
                if (p.equals(getPackageName()) || !seen.add(p)) continue;
                AppRow r = new AppRow();
                r.pkg = p;
                r.label = String.valueOf(ri.loadLabel(pm));
                try { r.icon = ri.loadIcon(pm); } catch (Exception ignore) {}
                out.add(r);
            }
            // Ayarlar listede yoksa ekle
            try {
                ResolveInfo st = pm.resolveActivity(new Intent(Settings.ACTION_SETTINGS), 0);
                if (st != null && seen.add(st.activityInfo.packageName)) {
                    AppRow r = new AppRow();
                    r.pkg = st.activityInfo.packageName;
                    r.label = String.valueOf(st.loadLabel(pm));
                    try { r.icon = st.loadIcon(pm); } catch (Exception ignore) {}
                    out.add(r);
                }
            } catch (Exception ignore) {}

            final Collator col = Collator.getInstance(new Locale("tr", "TR"));
            Collections.sort(out, (a, b) -> {
                boolean la = locked.contains(a.pkg), lb = locked.contains(b.pkg);
                if (la != lb) return la ? -1 : 1; // kilitliler üstte
                return col.compare(a.label, b.label);
            });
            runOnUiThread(() -> showApps(out, locked));
        }).start();
    }

    private void showApps(List<AppRow> apps, Set<String> locked) {
        if (isFinishing() || listBox == null) return;
        listBox.removeAllViews();
        rows.clear();
        selected.clear();
        selected.addAll(locked);
        int iconSize = Ui.dp(this, 40);
        for (final AppRow r : apps) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int pv = Ui.dp(this, 6);
            row.setPadding(0, pv, 0, pv);

            ImageView iv = new ImageView(this);
            if (r.icon != null) iv.setImageDrawable(r.icon);
            row.addView(iv, new LinearLayout.LayoutParams(iconSize, iconSize));

            TextView tv = Ui.text(this, r.label, 16, FG, false);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = Ui.dp(this, 12);
            row.addView(tv, tlp);

            CheckBox cb = new CheckBox(this);
            cb.setChecked(selected.contains(r.pkg));
            cb.setOnCheckedChangeListener((b, c) -> {
                if (c) selected.add(r.pkg); else selected.remove(r.pkg);
                updateSaveBtn();
            });
            row.addView(cb);
            row.setOnClickListener(v -> cb.toggle());

            r.view = row;
            r.cb = cb;
            rows.add(r);
            listBox.addView(row);
        }
        updateSaveBtn();
    }

    private void filter(String q) {
        String needle = q.trim().toLowerCase(new Locale("tr", "TR"));
        for (AppRow r : rows) {
            boolean show = needle.isEmpty() || r.label.toLowerCase(new Locale("tr", "TR")).contains(needle);
            r.view.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private void updateSaveBtn() {
        if (saveBtn != null) saveBtn.setText("Seçilenleri kilitle (" + selected.size() + ")");
    }

    private void confirmSave() {
        StringBuilder names = new StringBuilder();
        int n = 0;
        for (AppRow r : rows) {
            if (selected.contains(r.pkg)) {
                if (n < 15) names.append("• ").append(r.label).append('\n');
                n++;
            }
        }
        if (n > 15) names.append("… ve ").append(n - 15).append(" tane daha\n");
        String msg = n == 0
                ? "Hiçbir uygulama seçilmedi. Tüm kilitler kaldırılacak. Onaylıyor musun?"
                : n + " uygulama kilitlenecek:\n\n" + names + "\nOnaylıyor musun?";
        if (n > 0 && !isA11yEnabled()) {
            msg += "\n\nUyarı: Erişilebilirlik servisi kapalı. Açana kadar kilit çalışmaz.";
        }
        new AlertDialog.Builder(this)
                .setTitle("Onay")
                .setMessage(msg)
                .setPositiveButton("Onayla", (d, w) -> {
                    Store.get(this).setLockedApps(selected);
                    LockState.lockAll();
                    LockState.unlockSettings();
                    Toast.makeText(this, "Kaydedildi. Seçilen uygulamalar artık kilitli.", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("İptal", null)
                .show();
    }
}
