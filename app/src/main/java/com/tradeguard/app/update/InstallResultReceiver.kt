package com.tradeguard.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import com.tradeguard.app.profit.Notifier
import com.tradeguard.app.ui.L

/**
 * Result of the silent update try. Success: the app is already on the new version.
 * Anything else (Android wants a tap, or MIUI refused): one notification, tap opens the installer.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_SUCCESS) return
        L.load(c)
        Notifier.show(
            c, L.t("في تحديث جاهز", "Update ready"),
            L.t("نزّلته. اضغط هون وبعدين تحديث.", "Downloaded. Tap here, then Update."),
            Updater.installIntent(c),
        )
    }
}
