package com.tradeguard.app.ui

import android.content.Context
import android.view.View
import com.tradeguard.app.core.Prefs
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Language (Arabic / English) and 12-hour time. Call [load] before building any text. */
object L {
    @Volatile var ar = true
        private set

    fun load(c: Context) { ar = Prefs(c).language != "en" }

    fun t(arabic: String, english: String) = if (ar) arabic else english

    val dir get() = if (ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

    private val fmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    /** 10:05 PM / 10:05 م */
    fun clock(ms: Long): String {
        val s = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(fmt)
        return if (ar) s.replace("AM", "ص").replace("PM", "م") else s
    }

    /** Hour of day 0..23 -> "10 PM" / "10 م" */
    fun hour(h: Int): String {
        val h12 = if (h % 12 == 0) 12 else h % 12
        val am = h < 12
        return if (ar) "$h12 ${if (am) "ص" else "م"}" else "$h12 ${if (am) "AM" else "PM"}"
    }
}
