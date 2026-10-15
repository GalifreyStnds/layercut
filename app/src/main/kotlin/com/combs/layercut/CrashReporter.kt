package com.combs.layercut

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Saves the stack trace of a crash to the app's private storage so the next launch can show it.
 * The trace stays on the phone. Nothing is sent anywhere.
 */
object CrashReporter {
    private const val FILE_NAME = "last_crash.txt"
    private const val MAX_CHARS = 6_000

    /** Installs the handler. Call once from [android.app.Application.onCreate]. */
    fun install(context: Context) {
        val file = File(context.filesDir, FILE_NAME)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file.writeText(render(error))
            } catch (e: IOException) {
                // The app is already crashing. Report the failure and let the original handler finish.
                AppLog.error("crash_report_write_failed", e)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Returns the saved trace from the previous run, once, or null when there was no crash. */
    fun takeLastCrash(context: Context): String? {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile) return null
        return try {
            file.readText().take(MAX_CHARS)
        } catch (e: IOException) {
            AppLog.error("crash_report_read_failed", e)
            null
        } finally {
            file.delete()
        }
    }

    private fun render(error: Throwable): String {
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        return writer.toString()
    }
}
