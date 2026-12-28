package id.tubapustaka.tubamovietv

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class Update(val version: String, val apkUrl: String)

/**
 * Pembaruan aplikasi dari halaman Releases sebuah repositori GitHub publik.
 * Android menolak APK yang tanda tangannya berbeda, jadi hanya pemilik kunci yang bisa memperbarui.
 */
class Updates(private val context: Context, private val api: String = "https://api.github.com") {
    private val prefs = context.getSharedPreferences("movie24_updates", Context.MODE_PRIVATE)
    private val file = File(context.cacheDir, "pembaruan.apk")

    var repo: String
        get() = prefs.getString("repo", null)?.ifEmpty { null } ?: DEFAULT_REPO
        set(value) = prefs.edit().putString("repo", value).apply()

    val installedVersion: String
        get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    /** Mengembalikan null bila versi terpasang sudah yang terbaru. Dipanggil di thread latar. */
    fun check(repo: String): Update? {
        val text = try {
            Network.download("$api/repos/$repo/releases/latest", MAX_JSON_BYTES).toString(Charsets.UTF_8)
        } catch (e: HttpException) {
            throw IOException(if (e.code == 404) "Belum ada rilis di $repo, atau repositorinya tidak publik" else e.message)
        }
        return parse(text)?.takeIf { isNewer(it.version, installedVersion) }
    }

    /** Mengunduh APK dan memastikan isinya memang versi lebih baru dari aplikasi ini. */
    fun download(update: Update, onProgress: (Int) -> Unit) {
        file.outputStream().use { Network.copy(update.apkUrl, it, MAX_APK_BYTES, onProgress = onProgress) }
        val manager = context.packageManager
        val info = manager.getPackageArchiveInfo(file.path, 0) ?: throw IOException("Berkas pembaruan rusak")
        if (info.packageName != context.packageName) throw IOException("Berkas itu bukan aplikasi Movie 24")
        val installed = manager.getPackageInfo(context.packageName, 0).longVersionCode
        if (info.longVersionCode <= installed) throw IOException("Berkas itu bukan versi yang lebih baru")
    }

    /** Menyerahkan APK ke pemasang Android. Hasilnya dikirim sebagai siaran [ACTION_STATUS]. */
    fun install() {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("movie24", 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val status = Intent(ACTION_STATUS).setPackage(context.packageName)
            // Android mengisi hasilnya ke intent ini, jadi harus boleh diubah.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, status, flags).intentSender)
        }
    }

    companion object {
        const val DEFAULT_REPO = "rohmansyah1228/movie24"
        const val ACTION_STATUS = "id.tubapustaka.tubamovietv.UPDATE_STATUS"
        private const val MAX_JSON_BYTES = 1024 * 1024
        private const val MAX_APK_BYTES = 200 * 1024 * 1024

        /** Menerima "nama/repo" atau alamat lengkap github.com/nama/repo. */
        fun repoOrNull(text: String): String? =
            Regex("(?:(?:https://)?(?:www\\.)?github\\.com/)?([A-Za-z0-9-]+/(?!\\.+(?:/|$))[A-Za-z0-9._-]+?)(?:\\.git)?(?:/.*)?")
                .matchEntire(text.trim())?.groupValues?.get(1)

        /** Rilis tanpa berkas APK dianggap tidak ada. */
        fun parse(text: String): Update? {
            val release = JSONObject(text)
            val assets = release.optJSONArray("assets") ?: return null
            val url = (0 until assets.length()).map { assets.getJSONObject(it).optString("browser_download_url") }
                .firstOrNull { it.substringBefore('?').endsWith(".apk", ignoreCase = true) }?.let(::httpsUrlOrNull) ?: return null
            return Update(release.getString("tag_name").trim().removePrefix("v").removePrefix("V"), url)
        }

        fun isNewer(candidate: String, installed: String): Boolean {
            val (a, b) = listOf(candidate, installed).map { v -> Regex("\\d+").findAll(v.substringBefore('-')).map { it.value.toLong() }.toList() }
            return (0 until maxOf(a.size, b.size)).map { a.getOrElse(it) { 0 }.compareTo(b.getOrElse(it) { 0 }) }.firstOrNull { it != 0 } == 1
        }
    }
}
