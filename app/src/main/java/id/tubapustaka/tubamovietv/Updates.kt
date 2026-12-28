package id.tubapustaka.tubamovietv

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

data class Update(val code: Long, val version: String, val file: String, val sha256: String, val notes: String)

class Download(val id: Long, val running: Boolean)

/**
 * Pembaruan aplikasi dari cabang `rilis` di repositori GitHub: `versi.txt` menyebut APK terbaru di sebelahnya.
 * Android menolak APK yang kuncinya berbeda, jadi hanya pemilik kunci yang bisa memperbarui.
 */
class Updates(private val context: Context, private val base: String = "https://raw.githubusercontent.com/rohmansyah1228/movie24/rilis/") {
    private val downloads = context.getSystemService(DownloadManager::class.java)
    private val installed get() = context.packageManager.getPackageInfo(context.packageName, 0)
    val installedVersion: String get() = installed.versionName.orEmpty()

    /** Mengembalikan null bila versi terpasang sudah yang terbaru. Dipanggil di thread latar. */
    fun check(): Update? = parse(Network.download(base + "versi.txt", MAX_INFO_BYTES).toString(Charsets.UTF_8))
        .takeIf { it.code > installed.longVersionCode }

    /**
     * Menyerahkan unduhan ke Android; berkasnya masuk ke folder Download. Aplikasi ini sengaja tidak
     * memasangnya sendiri, supaya tidak perlu izin memasang aplikasi. Mengembalikan nomor unduhan.
     */
    fun download(update: Update): Long = downloads.enqueue(
        DownloadManager.Request(Uri.parse(base + update.file))
            .setTitle("Movie 24 ${update.version}")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, update.file)
    )

    /**
     * Unduhan versi ini yang masih tercatat di Android, atau null. Ditanyakan setiap kali, karena unduhan
     * tetap berjalan setelah Pengaturan ditutup dan bisa dibatalkan dari notifikasi tanpa kabar.
     */
    fun find(update: Update): Download? = downloads.query(DownloadManager.Query()).use { row ->
        val id = row.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
        val uri = row.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)
        val status = row.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
        generateSequence { if (row.moveToNext()) row else null }
            .firstOrNull { it.getString(uri) == base + update.file }
            ?.let { Download(it.getLong(id), it.getInt(status) !in ENDED) }
    }

    /** Memastikan berkasnya utuh dan sama dengan yang dirilis; bila tidak, unduhannya dihapus. */
    fun verify(id: Long, update: Update): Boolean {
        val same = runCatching {
            context.contentResolver.openInputStream(downloads.getUriForDownloadedFile(id))!!.use(::sha256) == update.sha256
        }.getOrDefault(false)
        if (!same) downloads.remove(id)
        return same
    }

    companion object {
        private const val MAX_INFO_BYTES = 64 * 1024
        private val ENDED = setOf(DownloadManager.STATUS_SUCCESSFUL, DownloadManager.STATUS_FAILED)

        fun parse(text: String): Update {
            val info = text.lines().filter { '=' in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
            val code = info["versionCode"]?.toLongOrNull()
            val file = info["file"].orEmpty()
            val hash = info["sha256"].orEmpty().lowercase()
            if (code == null || !Regex("[A-Za-z0-9._-]+\\.apk").matches(file) || !Regex("[0-9a-f]{64}").matches(hash)) {
                throw IOException("Keterangan versi tidak bisa dibaca")
            }
            return Update(code, info["versionName"].orEmpty(), file, hash, info["notes"].orEmpty())
        }

        fun sha256(input: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
