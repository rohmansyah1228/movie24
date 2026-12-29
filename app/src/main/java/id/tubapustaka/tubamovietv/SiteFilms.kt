package id.tubapustaka.tubamovietv

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Daftar film terakhir yang terbaca dari tiap situs, supaya beranda langsung terisi saat dibuka. */
class SiteFilmStore(context: Context) {
    private val prefs = context.getSharedPreferences("movie24_site_films", Context.MODE_PRIVATE)

    fun films(url: String): List<Movie> = runCatching {
        val array = JSONObject(prefs.getString(url, null) ?: return emptyList()).getJSONArray("films")
        (0 until array.length()).mapNotNull { Movie.fromJson(array.getJSONObject(it))?.copy(webPage = true) }
    }.getOrDefault(emptyList())

    /** Gambar kartu film ini di halaman depan situsnya. Alamat episodenya bisa lebih panjang daripada di kartu. */
    fun posterOf(pageUrl: String): String? = prefs.all.keys.flatMap(::films)
        .firstOrNull { "$pageUrl/".startsWith(it.streamUrl.trimEnd('/') + "/") }?.posterUrl

    fun isFresh(url: String, now: Long = System.currentTimeMillis()): Boolean = runCatching {
        val data = JSONObject(prefs.getString(url, null) ?: return false)
        data.optInt("version") == VERSION && now - data.getLong("time") in 0..MAX_AGE_MS
    }.getOrDefault(false)

    fun save(url: String, films: List<Movie>) {
        val data = JSONObject().put("version", VERSION).put("time", System.currentTimeMillis())
            .put("films", JSONArray().apply { films.forEach { put(it.toJson()) } })
        prefs.edit().putString(url, data.toString()).apply()
    }

    /** Daftar tetap tampil, tetapi dibaca ulang saat beranda dibuka. */
    fun expire() = prefs.edit().apply {
        prefs.all.keys.forEach { url ->
            runCatching { putString(url, JSONObject(prefs.getString(url, null)!!).put("time", 0).toString()) }
        }
    }.apply()

    fun keepOnly(urls: Collection<String>) {
        val old = prefs.all.keys - urls.toSet()
        if (old.isNotEmpty()) prefs.edit().apply { old.forEach(::remove) }.apply()
    }

    private companion object {
        /** Dinaikkan bila isi yang dibaca dari situs bertambah, supaya daftar lama dibaca ulang. */
        const val VERSION = 2
        const val MAX_AGE_MS = 3 * 60 * 60 * 1000L
    }
}

/**
 * Membuka halaman depan situs satu per satu di WebView tersembunyi, lalu membaca kartu filmnya.
 * Yang disimpan hanya judul, gambar, dan alamat halaman; filmnya tetap ditonton di situsnya.
 */
class SiteFilmLoader(private val container: FrameLayout, private val onLoaded: (url: String, films: List<Movie>) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<String>()
    private var web: WebView? = null
    private var found = emptyList<Movie>()
    private val script by lazy {
        container.resources.openRawResource(R.raw.site_films).bufferedReader().use { it.readText() }
    }

    fun load(urls: List<String>) {
        stop()
        queue += urls
        // Beri waktu beranda tampil lebih dulu.
        if (queue.isNotEmpty()) main.postDelayed(::next, 1_000)
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        queue.clear()
        close()
    }

    private fun close() {
        web?.let {
            container.removeView(it)
            it.destroy()
        }
        web = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun next() {
        close()
        val url = queue.removeFirstOrNull() ?: return
        found = emptyList()
        var upgraded = false
        val view = WebView(container.context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            isFocusable = false
            isFocusableInTouchMode = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return true
                    if (uri.scheme == "https") return false
                    // Banyak situs mengalihkan lewat http lebih dulu. Cukup sekali, agar tidak berputar terus.
                    if (uri.scheme == "http" && request.isForMainFrame && !upgraded) {
                        upgraded = true
                        view?.loadUrl(uri.buildUpon().scheme("https").build().toString())
                    }
                    return true
                }

                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler, error: SslError?) = handler.cancel()

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    main.removeCallbacksAndMessages(null)
                    finish(url, found)
                    return true
                }
            }
        }
        web = view
        // Di lapisan paling bawah: berukuran penuh agar gambar dimuat, tetapi tertutup beranda.
        container.addView(view, 0, FrameLayout.LayoutParams(-1, -1))
        view.loadUrl(url)
        main.postDelayed({ read(view, url, 1) }, STEP_MS)
        // Halaman yang macet tidak boleh menahan situs berikutnya; yang sudah terbaca tetap dipakai.
        main.postDelayed({ if (view === web) finish(url, found) }, STEP_MS * (MAX_READS + 4))
    }

    /** Situs memuat isinya bertahap, jadi dibaca berulang sampai jumlahnya tidak bertambah lagi. */
    private fun read(view: WebView, url: String, attempt: Int) {
        if (view !== web) return
        view.evaluateJavascript(script) { json ->
            if (view !== web) return@evaluateJavascript
            val films = parse(json, url, view.url ?: url).ifEmpty { found }
            val settled = attempt >= MIN_READS && films.size >= ENOUGH && films.size <= found.size
            found = films
            if (settled || attempt >= MAX_READS) {
                finish(url, films)
            } else {
                view.evaluateJavascript("scrollBy(0, innerHeight * 2)", null)
                main.postDelayed({ read(view, url, attempt + 1) }, STEP_MS)
            }
        }
    }

    private fun finish(url: String, films: List<Movie>) {
        main.removeCallbacksAndMessages(null)
        close()
        onLoaded(url, films)
        main.post(::next)
    }

    companion object {
        private const val STEP_MS = 2_000L
        private const val MIN_READS = 3
        private const val MAX_READS = 8
        private const val ENOUGH = 4

        /**
         * Isi halaman tidak dipercaya: hanya alamat HTTPS di situs yang sama yang diterima.
         * [openedUrl] berbeda dari [siteUrl] bila situs mengalihkan, misalnya ke m.situs.com.
         */
        fun parse(json: String?, siteUrl: String, openedUrl: String = siteUrl): List<Movie> {
            val hosts = setOf(hostOf(siteUrl), hostOf(openedUrl))
            val array = runCatching { JSONTokener(json.orEmpty()).nextValue() as? JSONArray }.getOrNull() ?: return emptyList()
            return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(Movie::fromJson) }
                .filter { hostOf(it.streamUrl) in hosts && it.posterUrl != null && it.streamUrl != siteUrl }
                .map { it.copy(title = it.title.take(120), genre = hostOf(siteUrl), description = "") }
                .distinctBy { it.streamUrl }
        }
    }
}
