package com.scrobblestats.app.data

import android.content.Context
import android.net.Uri
import com.scrobblestats.app.data.local.ScrobbleDao
import com.scrobblestats.app.data.local.ScrobbleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import java.io.Writer
import java.time.Instant

enum class ExportFormat(val mime: String, val extension: String) { CSV("text/csv", "csv"), JSON("application/json", "json") }

/** Streams the complete local scrobble history to a user-chosen file (Storage Access Framework). */
class Exporter(private val dao: ScrobbleDao) {

    suspend fun export(context: Context, uri: Uri, format: ExportFormat): Long = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot open $uri")
        out.bufferedWriter(Charsets.UTF_8).use { w -> write(w, format) }
    }

    /** Writes all scrobbles (oldest first by insertion) and returns how many were written. */
    suspend fun write(w: Writer, format: ExportFormat): Long {
        var count = 0L
        var lastId = 0L
        if (format == ExportFormat.CSV) w.write("timestamp,date_utc,artist,album,track\n") else w.write("[\n")
        while (true) {
            val page = dao.page(lastId, 2_000)
            if (page.isEmpty()) break
            for (s in page) {
                if (format == ExportFormat.CSV) w.write(csvLine(s))
                else { if (count > 0) w.write(",\n"); w.write(jsonObject(s)) }
                count++
            }
            lastId = page.last().id
        }
        if (format == ExportFormat.JSON) w.write("\n]\n")
        w.flush()
        return count
    }

    companion object {
        fun csvCell(v: String): String =
            if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

        fun csvLine(s: ScrobbleEntity) =
            listOf(s.uts.toString(), Instant.ofEpochSecond(s.uts).toString(), s.artist, s.album, s.track)
                .joinToString(",") { csvCell(it) } + "\n"

        fun jsonObject(s: ScrobbleEntity) = buildString {
            append("  {\"timestamp\":").append(s.uts)
            append(",\"date_utc\":").append(JsonPrimitive(Instant.ofEpochSecond(s.uts).toString()))
            append(",\"artist\":").append(JsonPrimitive(s.artist))
            append(",\"album\":").append(JsonPrimitive(s.album))
            append(",\"track\":").append(JsonPrimitive(s.track))
            append("}")
        }
    }
}
