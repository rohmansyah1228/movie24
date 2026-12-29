package id.tubapustaka.tubamovietv

import android.content.Context
import kotlin.math.abs

/** Posisi terakhir film di halaman web, supaya bisa dilanjutkan setelah halaman atau aplikasinya mati. */
class WatchSpot(context: Context) {
    private val prefs = context.getSharedPreferences("movie24_watch_spot", Context.MODE_PRIVATE)

    /** Waktu dalam detik. Iklan, siaran langsung, dan awal film tidak dicatat. */
    fun record(page: String, title: String, position: Double, duration: Double) {
        if (!duration.isFinite() || duration < MIN_FILM || !(position >= MIN_WATCHED)) return
        if (position > duration * FINISHED) {
            if (at(page, duration) > 0) clear()
            return
        }
        prefs.edit().putString("page", page).putString("title", title).putFloat("position", position.toFloat()).putFloat("duration", duration.toFloat()).apply()
    }

    fun clear() = prefs.edit().clear().apply()

    /** Film terakhir dan bagian yang sudah ditonton (0..1), untuk ditawarkan di beranda. */
    fun last(): Pair<Movie, Float>? {
        val page = httpsUrlOrNull(prefs.getString("page", null).orEmpty()) ?: return null
        val title = prefs.getString("title", null).orEmpty().ifBlank { hostOf(page) }
        val duration = prefs.getFloat("duration", 0f).takeIf { it > 0 } ?: return null
        return Movie(title, hostOf(page), "", page, webPage = true) to prefs.getFloat("position", 0f) / duration
    }

    fun minutesLeft(): Int = ((prefs.getFloat("duration", 0f) - prefs.getFloat("position", 0f)) / 60).toInt().coerceAtLeast(1)

    /** Nol bila halaman atau videonya berbeda dari yang tercatat. Panjang film yang sama bisa berselisih sedikit antar-server. */
    fun at(page: String, duration: Double): Double {
        val tolerance = maxOf(2.0, duration * 0.005)
        if (prefs.getString("page", null) != page || !(abs(prefs.getFloat("duration", 0f) - duration) < tolerance)) return 0.0
        return prefs.getFloat("position", 0f).toDouble()
    }

    private companion object {
        const val MIN_FILM = 300.0
        const val MIN_WATCHED = 60.0
        const val FINISHED = 0.95
    }
}
