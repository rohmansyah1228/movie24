package id.tubapustaka.tubamovietv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(val movie: Movie, val positionMs: Long, val durationMs: Long)

/** Posisi tontonan terakhir, terbaru di urutan pertama. */
class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("tuba_history", Context.MODE_PRIVATE)

    fun all(): List<HistoryEntry> {
        val array = JSONArray(prefs.getString("items", "[]"))
        return (0 until array.length()).mapNotNull { index ->
            val item = array.getJSONObject(index)
            Movie.fromJson(item.getJSONObject("movie"))?.let {
                HistoryEntry(it, item.getLong("position"), item.getLong("duration"))
            }
        }
    }

    fun positionOf(streamUrl: String): Long =
        all().firstOrNull { it.movie.streamUrl == streamUrl }?.positionMs ?: 0L

    /** Baru dibuka tidak dicatat; yang hampir selesai dihapus dari daftar. */
    fun record(movie: Movie, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0 || positionMs < MIN_POSITION_MS) return
        val others = all().filterNot { it.movie.streamUrl == movie.streamUrl }
        val finished = positionMs >= durationMs * 95 / 100
        write(if (finished) others else listOf(HistoryEntry(movie, positionMs, durationMs)) + others)
    }

    fun remove(streamUrl: String) = write(all().filterNot { it.movie.streamUrl == streamUrl })

    private fun write(entries: List<HistoryEntry>) {
        val array = JSONArray()
        entries.take(MAX_ENTRIES).forEach {
            array.put(
                JSONObject().put("movie", it.movie.toJson())
                    .put("position", it.positionMs).put("duration", it.durationMs)
            )
        }
        prefs.edit().putString("items", array.toString()).apply()
    }

    private companion object {
        const val MIN_POSITION_MS = 5_000L
        const val MAX_ENTRIES = 20
    }
}
