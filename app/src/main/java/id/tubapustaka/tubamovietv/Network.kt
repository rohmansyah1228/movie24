package id.tubapustaka.tubamovietv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.webkit.WebSettings
import android.widget.ImageView
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

object Network {
    private val executor = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    /** Menjalankan [work] di latar belakang, lalu [done] di main thread. */
    fun <T> run(work: () -> T, done: (Result<T>) -> Unit) {
        executor.execute {
            val result = runCatching(work)
            main.post { done(result) }
        }
    }

    fun download(url: String, maxBytes: Int, userAgent: String? = null, referer: String? = null): ByteArray {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            userAgent?.let { connection.setRequestProperty("User-Agent", it) }
            referer?.let { connection.setRequestProperty("Referer", it) }
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            if (connection.responseCode != 200) throw IOException("Server menjawab HTTP ${connection.responseCode}")
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    if (output.size() > maxBytes) throw IOException("Ukuran berkas terlalu besar")
                }
            }
            return output.toByteArray()
        } finally {
            connection.disconnect()
        }
    }
}

object Catalog {
    private const val MAX_BYTES = 4 * 1024 * 1024

    fun load(url: String): List<Movie> = parse(Network.download(url, MAX_BYTES).toString(Charsets.UTF_8))

    /** Menerima {"movies": [...]} atau langsung [...]. Item yang tidak valid dilewati. */
    fun parse(text: String): List<Movie> {
        val array = when (val root = JSONTokener(text.removePrefix("\uFEFF")).nextValue()) {
            is JSONArray -> root
            is JSONObject -> root.optJSONArray("movies")
            else -> null
        } ?: throw IOException("Format katalog tidak dikenali")
        return (0 until array.length())
            .mapNotNull { index -> array.optJSONObject(index)?.let(Movie::fromJson) }
            .distinctBy { it.streamUrl }
    }
}

object Posters {
    private const val MAX_BYTES = 8 * 1024 * 1024

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Poster bawaan aplikasi didahulukan, selebihnya diunduh dari alamat di katalog. */
    fun show(view: ImageView, movie: Movie, targetWidth: Int) {
        val bundled = FreeMovies.posterOf(movie)
        into(view, if (bundled == null) movie.posterUrl else null, targetWidth, if (movie.webPage) movie.streamUrl else null)
        if (bundled != null) view.setImageResource(bundled)
    }

    fun clear(view: ImageView) = into(view, null, 0)

    /** Membebaskan memori selama halaman web dibuka; memori TV biasanya kecil. */
    fun forget() = cache.evictAll()

    /** [page] adalah halaman yang memuat gambar ini. Banyak situs menolak permintaan yang bukan dari browser dan halamannya. */
    fun into(view: ImageView, url: String?, targetWidth: Int, page: String? = null) {
        view.tag = url
        // Kartu kecil dan latar besar memakai gambar yang sama dengan ukuran berbeda.
        val key = "$targetWidth $url"
        val cached = cache.get(key)
        view.setImageBitmap(cached)
        if (url == null || cached != null) return
        val agent = page?.let { browserAgent(view.context) }
        // Seperti browser, hanya alamat depan situsnya yang disebut.
        val referer = page?.let { "https://${URL(it).host}/" }
        Network.run({
            // Lewati antrean poster untuk kartu yang sudah digulir lewat.
            if (view.tag == url) decode(Network.download(url, MAX_BYTES, agent, referer), targetWidth) else null
        }) { result ->
            val bitmap = result.getOrNull() ?: return@run
            // Kartu bisa sudah didaur ulang untuk film lain, atau dilepas, selama unduhan.
            if (view.tag != url) return@run
            cache.put(key, bitmap)
            view.setImageBitmap(bitmap)
        }
    }

    private var agent: String? = null

    private fun browserAgent(context: Context): String? =
        agent ?: runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull().also { agent = it }

    private fun decode(bytes: ByteArray, targetWidth: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        var sample = 1
        while (options.outWidth / (sample * 2) >= targetWidth) sample *= 2
        options.inJustDecodeBounds = false
        options.inSampleSize = sample
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
