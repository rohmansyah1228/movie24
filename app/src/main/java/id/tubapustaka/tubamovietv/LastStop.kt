package id.tubapustaka.tubamovietv

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Kapan dan mengapa tontonan terakhir berhenti sendiri, supaya penyebabnya bisa dilihat di Pengaturan. */
class LastStop(private val context: Context) {
    private val prefs = context.getSharedPreferences("movie24_last_stop", Context.MODE_PRIVATE)

    /** Mesin halaman web mati; aplikasinya sendiri tetap berjalan. */
    fun pageDied(crashed: Boolean) = prefs.edit().putLong("time", System.currentTimeMillis())
        .putString("reason", if (crashed) "mesin halaman web macet" else "memori perangkat habis saat membuka halaman web").apply()

    fun describe(): String? {
        val page = prefs.getString("reason", null)?.let { prefs.getLong("time", 0) to it }
        val (time, reason) = listOfNotNull(page, appDied()).maxByOrNull { it.first } ?: return null
        return "Terakhir berhenti sendiri ${SimpleDateFormat("d/M HH.mm", Locale.ROOT).format(Date(time))}: $reason."
    }

    /** Pemakaian aplikasi tanpa mesin halaman web, dibanding seluruh RAM perangkat. */
    private fun usage(kilobytes: Long) =
        if (kilobytes <= 0) "" else " (aplikasi memakai ${kilobytes / 1024} MB, RAM perangkat ${totalMemoryMb(context)} MB)"

    /** Hanya bila aplikasi sedang tampil; dimatikan di latar belakang itu wajar. */
    private fun appDied(): Pair<Long, String>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val exits = runCatching {
            context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 10)
        }.getOrDefault(emptyList())
        return exits.filter { it.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE }.firstNotNullOfOrNull { exit ->
            val reason = when (exit.reason) {
                ApplicationExitInfo.REASON_LOW_MEMORY -> "memori perangkat habis" + usage(exit.rss)
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "aplikasi mengalami galat"
                ApplicationExitInfo.REASON_ANR -> "aplikasi tidak menanggapi"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "pemakaian daya atau memori berlebihan"
                ApplicationExitInfo.REASON_SIGNALED -> "dihentikan oleh sistem"
                else -> return@firstNotNullOfOrNull null
            }
            exit.timestamp to reason
        }
    }
}
