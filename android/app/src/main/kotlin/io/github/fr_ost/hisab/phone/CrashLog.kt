package io.github.fr_ost.hisab.phone

import android.content.Context
import android.os.Build
import io.github.fr_ost.hisab.BuildConfig
import java.io.File

/**
 * If Hisab ever stops working, the reason is kept on the phone and shown the
 * next time it opens, so the person can pass it on. No amounts or messages:
 * the kind of error, where in the program, and the version.
 */
object CrashLog {
    private fun file(context: Context) = File(context.filesDir, "last-problem.txt")

    fun install(context: Context) {
        // Only the file is held on to: every test has an application of its own, and none of them would ever go.
        val file = file(context)
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file.writeText(describe(error)) }
            before?.uncaughtException(thread, error)
        }
    }

    /** Short enough for one screenshot. An error's own words are left out: they can hold what was typed, or a message. */
    fun describe(error: Throwable): String = buildString {
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < 3) {
            val current = cause
            if (depth > 0) append("caused by ")
            appendLine(current.javaClass.name)
            val ours = current.stackTrace.filter { it.className.startsWith("io.github.fr_ost.hisab") }.take(6)
            (ours.ifEmpty { current.stackTrace.take(4) }).forEach { appendLine("  ${it.className.substringAfter("io.github.fr_ost.hisab.")}.${it.methodName}:${it.lineNumber}") }
            cause = current.cause?.takeIf { it !== current }
            depth++
        }
        append("Hisab ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}")
    }

    fun last(context: Context): String? = file(context).takeIf { it.length() > 0 }?.let { runCatching { it.readText() }.getOrNull() }

    fun clear(context: Context) {
        file(context).delete()
    }
}
