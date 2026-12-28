package com.sherifto.laserstrike

import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Stores diagnostic messages locally on this device.
 * No logs, camera frames, or personal data are uploaded or transmitted.
 */
object ErrorLogger {
    private const val PREFS_NAME = "laser_strike_diagnostics"
    private const val KEY_ENTRIES = "entries"
    private const val MAX_ENTRIES = 30
    private const val MAX_REPORT_CHARS = 24000

    @Volatile
    private var installed = false

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        installed = true

        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                append(
                    appContext,
                    "CRASH غير معالج",
                    "Thread: ${thread.name}\n" + throwable.stackTraceToString()
                )
            } catch (_: Throwable) {
                // Never prevent Android's original crash handler from running.
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun logInfo(context: Context, message: String) {
        append(context.applicationContext, "INFO", message)
    }

    fun logError(context: Context, title: String, error: Throwable) {
        append(
            context.applicationContext,
            "ERROR: $title",
            error.stackTraceToString()
        )
    }

    @Synchronized
    private fun append(context: Context, type: String, details: String) {
        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val oldEntries = preferences.getString(KEY_ENTRIES, "").orEmpty()
            .split("\n\n")
            .filter { it.isNotBlank() }
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val newEntry = "[$timestamp] $type\n$details"
        val updated = (oldEntries + newEntry).takeLast(MAX_ENTRIES).joinToString("\n\n")
        preferences.edit().putString(KEY_ENTRIES, updated).commit()
    }

    fun getReport(context: Context): String {
        val entries = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, "")
            .orEmpty()

        val report = if (entries.isBlank()) {
            "لا توجد أخطاء مسجلة حتى الآن.\nيمكنك استخدام زر الاختبار للتأكد من عمل التسجيل."
        } else {
            entries
        }

        return report.takeLast(MAX_REPORT_CHARS)
    }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ENTRIES)
            .commit()
    }
}
