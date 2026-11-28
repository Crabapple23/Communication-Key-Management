package com.substitute.manager.util

import android.os.Build
import com.substitute.manager.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object AppLogger {

    private const val MAX_ENTRIES = 600
    private val entries = CopyOnWriteArrayList<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    init {
        logHeader()
    }

    private fun logHeader() {
        entries.add("=== Substitute Diagnostic Log ===")
        entries.add("App: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        entries.add("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.BRAND}/${Build.DEVICE})")
        entries.add("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), Display=${Build.DISPLAY}")
        entries.add("=================================")
    }

    @Synchronized
    fun log(tag: String, message: String) {
        val ts = timeFormat.format(Date())
        val line = "[$ts][$tag] $message"
        entries.add(line)
        while (entries.size > MAX_ENTRIES) {
            entries.removeAt(0)
        }
    }

    @Synchronized
    fun exportText(): String {
        return entries.joinToString("\n")
    }

    @Synchronized
    fun clear() {
        entries.clear()
        logHeader()
    }
}
