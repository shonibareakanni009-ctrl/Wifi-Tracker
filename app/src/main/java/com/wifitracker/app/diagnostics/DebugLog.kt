package com.wifitracker.app.diagnostics

import android.content.Context
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.system.exitProcess

/**
 * Local-only diagnostics. Callers must use fixed event names and must never pass SSIDs,
 * package/app names, hostnames, IP addresses, traffic values, or user-entered text.
 */
object DebugLog {
    private const val PREFERENCES = "wifi_tracker_diagnostics"
    private const val KEY_ENABLED = "enabled"
    private const val LOG_FILE_NAME = "wifi-tracker-debug.log"
    private const val MAX_LOG_BYTES = 512 * 1024
    private const val RETAIN_LOG_BYTES = 256 * 1024

    private val initLock = Any()
    private val fileLock = Any()
    private val errorLock = Any()
    private val lastErrorAtMillis = mutableMapOf<String, Long>()
    private val suppressedErrorCounts = mutableMapOf<String, Int>()
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "WifiTrackerDiagnostics").apply { isDaemon = true }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabled: Boolean = true

    @Volatile
    private var previousCrashHandler: Thread.UncaughtExceptionHandler? = null

    fun initialize(context: Context) {
        synchronized(initLock) {
            if (appContext == null) {
                val app = context.applicationContext
                appContext = app
                enabled = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                    .getBoolean(KEY_ENABLED, true)
                installCrashHandler()
            }
        }
        record("app.opened", screen = "main")
    }

    fun isEnabled(): Boolean = enabled

    fun setEnabled(context: Context, shouldEnable: Boolean) {
        val app = context.applicationContext
        appContext = app
        app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, shouldEnable)
            .apply()

        if (shouldEnable) {
            enabled = true
            record("diagnostics.enabled", screen = "settings")
        } else {
            record("diagnostics.disabled", screen = "settings")
            enabled = false
        }
    }

    fun record(action: String, screen: String? = null) {
        if (!enabled) return
        val context = appContext ?: return
        val event = if (screen.isNullOrBlank()) action else "$action screen=$screen"
        val line = formatLine(event)
        try {
            writer.execute { appendLine(context, line) }
        } catch (_: RejectedExecutionException) {
            // Diagnostics must never interfere with app actions.
        }
    }

    /** Logs the action, exception type and a few stack frames; messages may contain private values. */
    fun recordError(action: String, error: Throwable, screen: String? = null) {
        val type = error.javaClass.simpleName
        val key = "$action|$type|${screen.orEmpty()}"
        val now = SystemClock.elapsedRealtime()
        val suppressedCount = synchronized(errorLock) {
            val previous = lastErrorAtMillis[key]
            if (previous != null && now - previous < 30_000L) {
                suppressedErrorCounts[key] = ((suppressedErrorCounts[key] ?: 0) + 1).coerceAtMost(9999)
                return
            }
            lastErrorAtMillis[key] = now
            suppressedErrorCounts.remove(key) ?: 0
        }
        val stack = error.stackTrace.take(4).joinToString(" <- ") { frame ->
            "${frame.className.substringAfterLast('.')}#${frame.methodName}:${frame.lineNumber}"
        }
        record(
            action = "error action=$action type=$type suppressed=$suppressedCount stack=$stack",
            screen = screen
        )
    }

    fun clear(context: Context) {
        val app = context.applicationContext
        appContext = app
        try {
            writer.execute {
                synchronized(fileLock) {
                    runCatching { logFile(app).delete() }
                    if (enabled) appendLineLocked(app, formatLine("diagnostics.cleared"))
                }
            }
        } catch (_: RejectedExecutionException) {
            // Ignore logger shutdown/rejection rather than affecting the UI.
        }
    }

    /** Writes a consistent snapshot after queued log events to a user-selected document URI. */
    suspend fun exportTo(context: Context, destination: Uri) {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val file = logFile(app)
            val snapshot = writer.submit(Callable {
                synchronized(fileLock) {
                    if (file.exists()) file.readText(Charsets.UTF_8)
                    else "No diagnostic events have been recorded yet.\n"
                }
            }).get()
            val output = app.contentResolver.openOutputStream(destination, "wt")
                ?: throw IOException("Could not open the selected document for writing.")
            output.use { it.write(snapshot.toByteArray(Charsets.UTF_8)) }
        }
    }

    private fun installCrashHandler() {
        previousCrashHandler = Thread.getDefaultUncaughtExceptionHandler()
        val delegate = previousCrashHandler
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (enabled) {
                val context = appContext
                if (context != null) {
                    val frames = error.stackTrace
                        .take(40)
                        .joinToString(separator = "\n") { frame ->
                            "  at ${clean(frame.className.substringAfterLast('.'))}.${clean(frame.methodName)}" +
                                "(${clean(frame.fileName ?: "Unknown")}:${frame.lineNumber})"
                        }
                    val crash = buildString {
                        append(formatLine("crash.uncaught thread=${clean(thread.name)} type=${clean(error.javaClass.simpleName)}"))
                        if (frames.isNotEmpty()) {
                            append('\n')
                            append(frames)
                        }
                    }
                    appendLine(context, crash, sync = true)
                }
            }

            if (delegate != null) {
                delegate.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    private fun appendLine(context: Context, line: String, sync: Boolean = false) {
        synchronized(fileLock) { appendLineLocked(context, line, sync) }
    }

    private fun appendLineLocked(context: Context, line: String, sync: Boolean = false) {
        runCatching {
            val file = logFile(context)
            FileOutputStream(file, true).use { stream ->
                stream.write((line + "\n").toByteArray(Charsets.UTF_8))
                if (sync) stream.fd.sync()
            }
            trimIfNeeded(file)
        }
    }

    private fun trimIfNeeded(file: File) {
        if (file.length() <= MAX_LOG_BYTES) return
        val bytes = file.readBytes()
        var start = (bytes.size - RETAIN_LOG_BYTES).coerceAtLeast(0)
        while (start < bytes.size && bytes[start] != '\n'.code.toByte()) start++
        if (start < bytes.size) start++
        val retained = bytes.copyOfRange(start, bytes.size)
        FileOutputStream(file, false).use { stream ->
            stream.write("[Earlier log entries trimmed; keeping recent activity]\n".toByteArray(Charsets.UTF_8))
            stream.write(retained)
        }
    }

    private fun logFile(context: Context): File = File(context.filesDir, LOG_FILE_NAME)

    private fun formatLine(event: String): String {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
        return "$timestamp | ${clean(event)}"
    }

    private fun clean(value: String): String = value
        .replace(Regex("[\\r\\n\\t]+"), " ")
        .filterNot(Char::isISOControl)
        .take(240)
}
