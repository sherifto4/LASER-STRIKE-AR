package com.sherifto.laserstrike

import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only diagnostics. Never receives camera frames, image bytes, or user-entered content.
 * Entries are bounded and stored in app-private SharedPreferences.
 */
object ErrorLogger {
    private const val PREFS_NAME = "laser_strike_diagnostics"
    private const val KEY_ENTRIES = "entries"
    private const val ENTRY_SEPARATOR = "\n\n--- LASER STRIKE LOG ---\n\n"
    private const val MAX_ENTRIES = 40
    private const val MAX_ENTRY_CHARS = 12_000
    private const val MAX_REPORT_CHARS = 48_000

    @Volatile private var installed = false

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                append(
                    appContext, "FATAL", "UncaughtExceptionHandler / ${thread.name}",
                    throwable.message ?: throwable.javaClass.name,
                    throwable.stackTraceToString()
                )
            } catch (_: Throwable) {
                // Keep the original Android crash path alive.
            }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    fun logInfo(context: Context, message: String, location: String = "app") {
        append(context.applicationContext, "INFO", location, message, "")
    }

    fun logError(
        context: Context,
        title: String,
        error: Throwable,
        location: String = "unknown"
    ) {
        append(
            context.applicationContext, "ERROR", location,
            title + ": " + (error.message ?: error.javaClass.simpleName),
            error.stackTraceToString()
        )
    }

    fun logMessage(
        context: Context,
        severity: String,
        location: String,
        message: String,
        stackTrace: String = ""
    ) {
        append(context.applicationContext, severity, location, message, stackTrace)
    }

    @Synchronized
    private fun append(
        context: Context,
        severity: String,
        location: String,
        message: String,
        stackTrace: String
    ) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val appVersion = try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            @Suppress("DEPRECATION")
            val versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            "${info.versionName ?: "unknown"} ($versionCode)"
        } catch (_: Exception) {
            "unknown"
        }

        val entry = buildString {
            append("[$timestamp] [$severity]\n")
            append("Location: ").append(location.take(300)).append('\n')
            append("Message: ").append(message.take(2_000)).append('\n')
            append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
            append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            append("App: ").append(appVersion).append('\n')
            if (stackTrace.isNotBlank()) append("Stack trace:\n").append(stackTrace.take(8_000))
        }.take(MAX_ENTRY_CHARS)

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val old = prefs.getString(KEY_ENTRIES, "").orEmpty()
            .split(ENTRY_SEPARATOR).filter { it.isNotBlank() }
        val updated = (old + entry).takeLast(MAX_ENTRIES)
            .joinToString(ENTRY_SEPARATOR).takeLast(MAX_REPORT_CHARS)

        // Flush synchronously so fatal crash details survive process termination.
        prefs.edit().putString(KEY_ENTRIES, updated).commit()
    }

    fun getReport(context: Context): String {
        val entries = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, "").orEmpty()
        return if (entries.isBlank()) "لا توجد أخطاء مسجلة حتى الآن."
        else entries.takeLast(MAX_REPORT_CHARS)
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(KEY_ENTRIES).commit()
    }
}
