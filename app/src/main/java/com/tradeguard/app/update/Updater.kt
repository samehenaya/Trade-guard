package com.tradeguard.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app update: reads the GitHub "latest" release, downloads TradeGuard.apk and installs it
 * with the system PackageInstaller session (no file manager, no browser). Settings are kept,
 * because an update over the top keeps the app's data and the accessibility switch.
 * Call [check] and [downloadAndInstall] off the main thread.
 */
object Updater {
    const val ACTION_INSTALL_RESULT = "com.tradeguard.app.INSTALL_RESULT"
    const val RELEASE_PAGE = "https://github.com/samehenaya/Trade-guard/releases/latest"
    private const val API = "https://api.github.com/repos/samehenaya/Trade-guard/releases/tags/latest"
    private val codeRegex = Regex("versionCode=(\\d+)")

    data class Release(val versionCode: Long, val apkUrl: String)

    fun installedCode(c: Context): Long {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    }

    fun check(): Release? {
        val json = JSONObject(get(API).bufferedReader().use { it.readText() })
        val code = codeRegex.find(json.optString("body"))?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val assets = json.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk")) return Release(code, a.getString("browser_download_url"))
        }
        return null
    }

    fun download(c: Context, r: Release): File {
        val f = File(c.cacheDir, "update.apk")
        get(r.apkUrl).use { input -> f.outputStream().use { input.copyTo(it) } }
        return f
    }

    fun install(c: Context, apk: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            // The result goes to the open main screen (not a background receiver): MIUI blocks
            // confirm screens started from the background, which aborts the install.
            val result = Intent(c, com.tradeguard.app.MainActivity::class.java)
                .setAction(ACTION_INSTALL_RESULT)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending = PendingIntent.getActivity(c, id, result, flags)
            s.commit(pending.intentSender)
        }
    }

    private fun get(url: String) = (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = 15000
        readTimeout = 30000
        instanceFollowRedirects = true
        setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
        setRequestProperty("User-Agent", "TradeGuard-app")
        if (responseCode !in 200..299) throw IllegalStateException("HTTP $responseCode")
        inputStream
    }
}
