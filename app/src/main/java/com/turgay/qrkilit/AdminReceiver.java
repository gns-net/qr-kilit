package com.turgay.qrkilit;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

/** Cihaz yöneticisi: açıkken uygulama, önce Ayarlar'dan yönetici kapatılmadan kaldırılamaz. */
public class AdminReceiver extends DeviceAdminReceiver {
    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        return "QR Kilit'in kaldırma koruması kapatılacak. Emin misin?";
    }
}
