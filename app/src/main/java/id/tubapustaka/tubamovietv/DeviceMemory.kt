package id.tubapustaka.tubamovietv

import android.app.ActivityManager
import android.content.Context
import android.os.Debug

private const val MB = 1_048_576L
private const val ENOUGH_BYTES = 2_600_000_000L

private fun memoryInfo(context: Context) =
    ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }

fun totalMemoryMb(context: Context) = memoryInfo(context).totalMem / MB

/** TV dengan RAM sampai 2 GB. Di sini simpanan film dan P2P dibatasi. */
fun hasSmallMemory(context: Context) = memoryInfo(context).totalMem < ENOUGH_BYTES

/** Pemutar P2P menyimpan potongan film di memori untuk dibagikan. Di TV dengan RAM kecil itu dimatikan sejak awal. */
class P2p(context: Context) {
    private val prefs = context.getSharedPreferences("movie24_p2p", Context.MODE_PRIVATE)
    private val byDefault = !hasSmallMemory(context)

    var allowed: Boolean
        get() = prefs.getBoolean("allowed", byDefault)
        set(value) = prefs.edit().putBoolean("allowed", value).apply()
}

/**
 * Keadaan memori terburuk selama tontonan terakhir, supaya bisa dilihat di Pengaturan, juga setelah aplikasinya mati.
 * Mesin halaman web tidak bisa diukur langsung, jadi RAM kosong seluruh perangkat ikut dicatat.
 */
class MemoryLog(private val context: Context) {
    private val prefs = context.getSharedPreferences("movie24_memory", Context.MODE_PRIVATE)
    private var free = Long.MAX_VALUE
    private var used = 0L

    @Synchronized
    fun record(appMb: Long = Debug.getPss() / 1024) {
        val now = memoryInfo(context).availMem / MB
        if (now >= free && appMb <= used) return
        free = minOf(free, now)
        used = maxOf(used, appMb)
        prefs.edit().putLong("free", free).putLong("used", used).apply()
    }

    fun describe(): String? {
        if (!prefs.contains("free")) return null
        return "Tontonan terakhir: aplikasi paling banyak ${prefs.getLong("used", 0)} MB, RAM kosong paling sedikit " +
            "${prefs.getLong("free", 0)} dari ${totalMemoryMb(context)} MB."
    }
}
