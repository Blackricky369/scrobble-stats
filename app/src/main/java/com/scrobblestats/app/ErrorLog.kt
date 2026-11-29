package com.scrobblestats.app

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local log (files/errors.log): errors and – to see what scrobbling does – scrobble events. Never leaves the device unless the user shares it –
 * no analytics, no crash reporter. Rotates at [MAX_BYTES].
 */
object ErrorLog {
    private const val MAX_BYTES = 128 * 1024
    private var file: File? = null
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    fun init(context: Context) {
        file = File(context.filesDir, "errors.log")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { write("CRASH", "Uncaught in ${thread.name}", e) }
            previous?.uncaughtException(thread, e)
        }
    }

    fun log(tag: String, message: String, error: Throwable? = null) = runCatching { write(tag, message, error) }

    /** Normal event (not an error), e.g. "scrobble queued". */
    fun info(tag: String, message: String) = runCatching { write("$tag/i", message, null) }

    @Synchronized private fun write(tag: String, message: String, error: Throwable?) {
        val f = file ?: return
        if (f.exists() && f.length() > MAX_BYTES) {
            val keep = f.readText().takeLast(MAX_BYTES / 2)
            f.writeText(keep.substringAfter('\n', keep))
        }
        val trace = error?.let { e ->
            StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString().lineSequence().take(12).joinToString("\n") { "    $it" }
        }
        f.appendText(buildString {
            append(stamp.format(Date())).append(" [").append(tag).append("] ").append(message.take(500)).append('\n')
            if (trace != null) append(trace).append('\n')
        })
    }

    @Synchronized fun read(): String = file?.takeIf { it.exists() }?.readText().orEmpty()

    @Synchronized fun clear() { file?.delete() }

    fun sizeBytes(): Long = file?.takeIf { it.exists() }?.length() ?: 0L
}
