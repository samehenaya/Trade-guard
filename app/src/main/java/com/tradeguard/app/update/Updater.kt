package com.tradeguard.app.update

import android.content.Context
import android.content.Intent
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
    // Plain release downloads: not limited like the GitHub API (60 calls an hour per network).
    private const val DL = "https://github.com/samehenaya/Trade-guard/releases/download/latest/"

    /** Why the last check failed, in words (shown to the user). */
    @Volatile var lastError: String = ""
    private val codeRegex = Regex("versionCode=(\\d+)")

    data class Release(val versionCode: Long, val apkUrl: String)

    fun installedCode(c: Context): Long {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    }

    fun check(): Release? {
        lastError = ""
        try {
            val code = get(DL + "version.txt").bufferedReader().use { it.readText() }.trim().toLongOrNull()
            if (code != null) return Release(code, DL + "TradeGuard.apk")
        } catch (e: Exception) { lastError = e.message ?: e.javaClass.simpleName }
        return try { checkApi() } catch (e: Exception) {
            lastError = (if (lastError.isEmpty()) "" else "$lastError; ") + (e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    private fun checkApi(): Release? {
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

    /**
     * Hands the APK to the phone's own installer screen (the same one the browser uses).
     * The PackageInstaller session way was refused on MIUI ("INSTALL_FAILED_ABORTED: Permission denied").
     */
    fun install(c: Context, apk: File) {
        c.startActivity(installIntent(c))
    }

    /**
     * Best effort silent update (Android 12+, only allowed when this app installed itself before).
     * The result goes to [InstallResultReceiver]; if Android wants a tap or refuses, it posts a
     * notification that opens the normal installer.
     */
    fun trySilent(c: Context, apk: File) {
        val pi = c.packageManager.packageInstaller
        val params = android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
            val pending = android.app.PendingIntent.getBroadcast(
                c, id, Intent(c, InstallResultReceiver::class.java).setPackage(c.packageName), flags,
            )
            s.commit(pending.intentSender)
        }
    }

    /** Opens the phone's installer on the downloaded cache/update.apk. */
    fun installIntent(c: Context): Intent {
        val uri = android.net.Uri.parse("content://${c.packageName}.apk/update.apk")
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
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
