package id.tubapustaka.tubamovietv

import android.content.Context
import kotlin.math.abs

/** Posisi terakhir film di halaman web, supaya bisa dilanjutkan setelah halaman atau aplikasinya mati. */
class WatchSpot(context: Context) {
    private val prefs = context.getSharedPreferences("movie24_watch_spot", Context.MODE_PRIVATE)

    /** Waktu dalam detik. Iklan, siaran langsung, dan awal film tidak dicatat. */
    fun record(page: String, position: Double, duration: Double) {
        if (!duration.isFinite() || duration < MIN_FILM || !(position >= MIN_WATCHED)) return
        if (position > duration * FINISHED) {
            if (at(page, duration) > 0) prefs.edit().clear().apply()
            return
        }
        prefs.edit().putString("page", page).putFloat("position", position.toFloat()).putFloat("duration", duration.toFloat()).apply()
    }

    /** Nol bila halaman atau videonya berbeda dari yang tercatat. */
    fun at(page: String, duration: Double): Double {
        if (prefs.getString("page", null) != page || !(abs(prefs.getFloat("duration", 0f) - duration) < 2)) return 0.0
        return prefs.getFloat("position", 0f).toDouble()
    }

    private companion object {
        const val MIN_FILM = 300.0
        const val MIN_WATCHED = 60.0
        const val FINISHED = 0.95
    }
}
