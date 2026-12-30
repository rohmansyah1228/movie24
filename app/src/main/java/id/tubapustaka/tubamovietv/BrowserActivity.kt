package id.tubapustaka.tubamovietv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** Diisi hanya oleh aplikasi percobaan (src/uji), untuk melayani halaman ujinya dari dalam APK. */
internal var testPages: ((Uri) -> WebResourceResponse?)? = null

class BrowserActivity : Activity() {
    companion object {
        private const val MAX_HTML_BYTES = 6 * 1024 * 1024
        const val EXTRA_URL = "initial_url"
        private const val EXTRA_LIGHT = "without_images"
        private const val EXTRA_WAIT = "wait_for_user"
        private const val RETRY_MS = 5_000L
        private const val RETRY_GAP_MS = 60_000L
        private const val AWAKE_MS = 60_000L
        internal var diedAt = -RETRY_GAP_MS

        /** Galat Wi-Fi yang tidak stabil, yang tidak punya kode sendiri di WebView. */
        private val UNSTABLE = Regex("NETWORK_CHANGED|EMPTY_RESPONSE|HTTP2|QUIC|NETWORK_IO")
        private val OFFLINE_ERRORS = setOf<Int?>(
            WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT, WebViewClient.ERROR_IO
        )

        /** Pemutar P2P menyimpan dan membagikan potongan film lewat WebRTC; tanpa itu film diambil langsung dari server. */
        private const val NO_P2P = "try{for(const k of ['RTCPeerConnection','webkitRTCPeerConnection','RTCDataChannel'])delete window[k]}catch(e){}\n"
    }

    private lateinit var address: EditText
    private lateinit var web: WebView
    private lateinit var bar: LinearLayout
    private lateinit var saveButton: TextView
    private lateinit var menuButton: View
    private val sources by lazy { SourceStore(this) }
    private var backPressed = false
    private var backHeld = false
    private lateinit var loadingBar: ProgressBar
    private lateinit var welcome: View
    private lateinit var trouble: View
    private lateinit var troubleText: TextView
    private lateinit var troubleButton: TextView
    private var onTroubleButton = {}
    private var pageFailed = false
    // Selagi alamat diketik, jangan memuat apa pun.
    private val retryPage = Runnable { if (address.hasFocus()) retryLater() else reloadFailedPage() }
    private lateinit var siteTiles: LinearLayout
    private lateinit var root: FrameLayout
    private lateinit var page: LinearLayout
    private val watchSpot by lazy { WatchSpot(applicationContext) }
    private val memoryLog by lazy { MemoryLog(applicationContext) }

    /** Salinan alamat halaman untuk PageBridge, yang berjalan di luar thread utama. */
    @Volatile private var pageUrl = ""
    private var lastUpgrade = ""
    private var lastUpgradeAt = 0L
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private val navScript by lazy {
        resources.openRawResource(R.raw.tv_nav).bufferedReader().use { it.readText() }
            .replace("const SMALL_MEMORY = false;", "const SMALL_MEMORY = ${hasSmallMemory(this)};")
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Posters.forget()

        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BG)
        }
        address = EditText(this).apply {
            hint = "Ketik alamat situs, misalnya vidio.com"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            styleAsTvField()
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    loadAddress()
                    true
                } else false
            }
        }
        saveButton = tvButton("Simpan") { toggleSaved() }.apply { visibility = View.GONE }
        bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(6))
            addView(ImageView(context).apply { setImageResource(R.drawable.logo) }, LinearLayout.LayoutParams(-2, dp(26)))
            addView(address, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(14), 0, dp(12), 0) })
            addView(tvButton("Buka") { loadAddress() }, LinearLayout.LayoutParams(-2, dp(38)))
            addView(saveButton, LinearLayout.LayoutParams(-2, dp(38)).apply { marginStart = dp(10) })
        }
        page.addView(bar)
        loadingBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(COLOR_ACCENT)
            visibility = View.GONE
        }
        menuButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_more)
            scaleType = ImageView.ScaleType.CENTER
            background = rounded(COLOR_BG, 22)
            alpha = 0.6f
            contentDescription = "Tampilkan alamat dan tombol Simpan"
            visibility = View.GONE
            setOnClickListener { showBar() }
        }
        welcome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(COLOR_BG)
            addView(label("Mau buka situs apa?", 28f, weight = EXTRABOLD), LinearLayout.LayoutParams(-2, -2))
            siteTiles = LinearLayout(context).apply {
                // Ruang agar ubin yang membesar saat fokus tidak terpotong.
                setPadding(dp(40), dp(10), dp(24), dp(10))
                clipToPadding = false
            }
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                isFocusable = false
                addView(siteTiles)
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
            addView(
                label("Tahan tombol Back, atau sentuh tombol titik tiga, untuk memunculkan kolom alamat dan tombol Simpan.", 15f, COLOR_MUTED),
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) }
            )
        }

        troubleText = label("", 26f, weight = EXTRABOLD).apply { gravity = Gravity.CENTER }
        troubleButton = tvButton("") { onTroubleButton() }
        trouble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(COLOR_BG)
            setPadding(dp(60), 0, dp(60), 0)
            isClickable = true
            visibility = View.GONE
            addView(troubleText, LinearLayout.LayoutParams(-2, -2))
            addView(troubleButton, LinearLayout.LayoutParams(-2, dp(48)).apply { topMargin = dp(24) })
        }

        web = WebView(this).apply {
            defaultFocusHighlightEnabled = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            // Harus true agar onCreateWindow dipanggil dan bisa menolak jendela baru.
            settings.setSupportMultipleWindows(true)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.safeBrowsingEnabled = true
            // Saat memori habis, mesin halaman yang dikorbankan, bukan seluruh aplikasi, supaya filmnya bisa dibuka lagi.
            // Tidak dilonggarkan saat tersembunyi, karena video layar penuh memang menutupi WebView-nya.
            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, false)
            // Halaman yang baru saja mati dibuka lagi tanpa gambar agar memorinya cukup untuk film.
            settings.blockNetworkImage = intent.hasExtra(EXTRA_LIGHT)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return true
                    if (uri.scheme == "https") return false
                    if (uri.scheme == "http" && request.isForMainFrame) {
                        openAsHttps(uri.buildUpon().scheme("https").build().toString(), request.isRedirect)
                    }
                    return true
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest) =
                    testPages?.invoke(request.url) ?: super.shouldInterceptRequest(view, request)

                // Juga dipanggil saat situs berpindah halaman tanpa memuat ulang.
                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    pageUrl = currentPage().orEmpty()
                    if (pageUrl != intent.getStringExtra(EXTRA_LIGHT)) settings.blockNetworkImage = false
                    showAddress()
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    if (request?.isForMainFrame != true) return
                    showLoadError(error?.errorCode, error?.description?.toString().orEmpty())
                }

                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler, error: SslError?) {
                    handler.cancel()
                    Toast.makeText(this@BrowserActivity, "Sertifikat keamanan situs tidak valid", Toast.LENGTH_LONG).show()
                    showBar()
                }

                override fun onSafeBrowsingHit(
                    view: WebView?,
                    request: WebResourceRequest?,
                    threatType: Int,
                    callback: SafeBrowsingResponse
                ) {
                    callback.backToSafety(true)
                    Toast.makeText(this@BrowserActivity, "Halaman diblokir oleh Safe Browsing", Toast.LENGTH_LONG).show()
                }

                // Tanpa ini Android ikut mematikan aplikasi, misalnya saat memori TV habis.
                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    LastStop(this@BrowserActivity).pageDied(crashed = detail?.didCrash() == true)
                    reopen()
                    return true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    // Dipanggil juga untuk halaman galat, setelah onReceivedError.
                    if (!pageFailed) hideTrouble()
                    showAddress()
                    refreshSavedImage()
                    // Cadangan untuk WebView lama; skrip mengabaikan pemasangan ganda.
                    view?.evaluateJavascript(navScript, null)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadingBar.progress = newProgress
                    loadingBar.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?
                ): Boolean {
                    Toast.makeText(this@BrowserActivity, "Popup/jendela baru diblokir", Toast.LENGTH_SHORT).show()
                    return false
                }

                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    if (fullscreenView != null) {
                        callback.onCustomViewHidden()
                        return
                    }
                    fullscreenView = view
                    fullscreenCallback = callback
                    view.setBackgroundColor(Color.BLACK)
                    view.keepScreenOn = true
                    view.defaultFocusHighlightEnabled = false
                    page.visibility = View.INVISIBLE
                    root.addView(view, FrameLayout.LayoutParams(-1, -1))
                    view.requestFocus()
                }

                override fun onHideCustomView() = closeFullscreen()
            }
            // Hanya situs yang tampak selama halaman ditelusuri.
            setOnFocusChangeListener { _, focused -> if (focused) hideBar() }
            setOnTouchListener { _, _ -> hideBar(); allowPlayback(); false }
            viewTreeObserver.addOnTouchModeChangeListener { showMenuButton() }
            addJavascriptInterface(PageBridge(), "TubaTV")
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            // Memasang navigasi remote juga di dalam iframe pemutar.
            WebViewCompat.addDocumentStartJavaScript(web, if (intent.hasExtra(EXTRA_LIGHT) || !P2p(this).allowed) NO_P2P + navScript else navScript, setOf("*"))
        }
        // Halaman kosong di balik layar sambutan tidak boleh merebut fokus remote.
        web.visibility = View.INVISIBLE
        page.addView(FrameLayout(this).apply {
            addView(web, FrameLayout.LayoutParams(-1, -1))
            addView(welcome, FrameLayout.LayoutParams(-1, -1))
            addView(trouble, FrameLayout.LayoutParams(-1, -1))
            addView(menuButton, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(14), dp(14)) })
            addView(loadingBar, FrameLayout.LayoutParams(-1, dp(4), Gravity.TOP))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        page.avoidCutoutAndKeyboard()
        root = FrameLayout(this).apply { addView(page) }
        setContentView(root)
        hideSystemBars()
        val initialUrl = intent.getStringExtra(EXTRA_URL)
        if (!initialUrl.isNullOrBlank()) {
            address.setText(initialUrl)
            if (intent.getBooleanExtra(EXTRA_WAIT, false)) {
                hideBar(always = true)
                showTrouble("Memori TV penuh, halaman ini berhenti dua kali.\nTutup aplikasi lain, lalu lanjutkan filmnya.", "Lanjutkan") {
                    hideTrouble()
                    loadAddress()
                }
            } else loadAddress()
        } else {
            address.requestFocus()
        }
    }

    private fun loadAddress() {
        val value = typedUrlOrNull(address.text.toString())
        if (value == null) {
            address.error = "Alamat HTTPS tidak valid"
            return
        }
        address.setText(value)
        welcome.visibility = View.GONE
        web.visibility = View.VISIBLE
        pageUrl = value
        pageFailed = false
        intent.removeExtra(EXTRA_WAIT)
        hideTrouble()
        // Halaman film boleh langsung memutar, seperti di Chrome. Halaman depan tidak, supaya cuplikannya tidak berisik.
        web.settings.mediaPlaybackRequiresUserGesture = isFrontPage(value)
        web.loadUrl(value)
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(address.windowToken, 0)
        web.requestFocus()
    }

    /** Situs dan film yang sudah disimpan, sebagai pilihan sebelum mengetik alamat. */
    private fun showSavedSites() {
        val focused = siteTiles.focusedChild?.let(siteTiles::indexOfChild)
        siteTiles.removeAllViews()
        sources.all().filter { it.type != SourceType.CATALOG }.sortedBy { it.type != SourceType.WEB }.forEach { source ->
            val icon = if (source.type == SourceType.WEB) R.drawable.ic_globe else R.drawable.ic_film
            siteTiles.addView(siteTile(source.name, icon) {
                address.setText(source.url)
                loadAddress()
            })
        }
        if (focused != null) (siteTiles.getChildAt(focused.coerceAtMost(siteTiles.childCount - 1)) ?: address).requestFocus()
    }

    private fun currentPage() = httpsUrlOrNull(web.url.orEmpty())

    private fun showAddress() {
        val url = currentPage() ?: return
        if (!address.hasFocus()) address.setText(url)
        saveButton.visibility = View.VISIBLE
        saveButton.text = if (sources.all().any { it.url == url }) "Tersimpan" else "Simpan"
    }

    /** Menyimpan halaman yang sedang dibuka ke beranda, atau menghapusnya bila sudah tersimpan. */
    private fun toggleSaved() {
        val url = currentPage() ?: return
        val saved = sources.all().firstOrNull { it.url == url }
        if (saved != null) {
            sources.delete(saved.id)
            showAddress()
            Toast.makeText(this, "Dihapus dari beranda", Toast.LENGTH_SHORT).show()
            return
        }
        web.evaluateJavascript(SavedPage.SCRIPT) { json ->
            // Tombol bisa tertekan dua kali sebelum halaman menjawab.
            if (sources.all().any { it.url == url }) return@evaluateJavascript
            val info = SavedPage.parse(json, url)
            if (isFrontPage(url)) {
                // Halaman depan disimpan sebagai situs, jadi daftar filmnya ikut tampil di beranda.
                sources.save(Source(SourceStore.newId(), hostOf(url), url, SourceType.WEB))
            } else {
                // Disimpan dulu, karena browser bisa langsung ditutup selagi sampulnya diperiksa.
                val image = SiteFilmStore(this).posterOf(url) ?: info.imageUrl ?: info.shownUrl
                sources.save(Source(SourceStore.newId(), info.title, url, SourceType.PAGE, image))
                improveSavedImage(url, info)
            }
            showAddress()
            Toast.makeText(this, "Disimpan ke beranda", Toast.LENGTH_SHORT).show()
        }
    }

    /** Membetulkan sampul yang tersimpan keliru begitu halamannya dibuka lagi. */
    private fun refreshSavedImage() {
        val url = currentPage() ?: return
        if (savedPage(url) == null) return
        web.evaluateJavascript(SavedPage.SCRIPT) { json -> improveSavedImage(url, SavedPage.parse(json, url)) }
    }

    private fun savedPage(url: String) = sources.all().firstOrNull { it.url == url && it.type == SourceType.PAGE }

    /** Mencari sampul yang benar di jaringan. Tetap selesai walau browser sudah ditutup. */
    private fun improveSavedImage(url: String, info: SavedPage) {
        val agent = web.settings.userAgentString
        val card = SiteFilmStore(this).posterOf(url)
        fun coverIn(address: String) = runCatching {
            SavedPage.imageFromHtml(Network.download(address, MAX_HTML_BYTES, agent).toString(Charsets.UTF_8))
        }.getOrNull()
        Network.run({ (if (info.stale) coverIn(url) else info.imageUrl) to coverIn(SavedPage.frontPageOf(url)) }) { result ->
            val (cover, logo) = result.getOrNull() ?: return@run
            val saved = savedPage(url) ?: return@run
            // Gambar yang kebetulan tampak di layar tidak boleh mengganti sampul yang sudah ada.
            val kept = saved.imageUrl?.takeIf { it.substringBefore('?') != logo?.substringBefore('?') }
            val image = SavedPage.pickImage(cover, logo, card, kept ?: info.shownUrl)
            if (image != saved.imageUrl) sources.save(saved.copy(imageUrl = image))
        }
    }

    /** Internet yang putus dicoba lagi sendiri; galat lain, misalnya alamat salah, dikembalikan ke pengguna. */
    internal fun showLoadError(code: Int?, reason: String = "") {
        if (code !in OFFLINE_ERRORS && !UNSTABLE.containsMatchIn(reason)) {
            Toast.makeText(this, "Halaman tidak bisa dibuka", Toast.LENGTH_LONG).show()
            showBar()
            return
        }
        pageFailed = true
        showTrouble("Internet terputus atau alamatnya salah.\nHalaman ini dicoba lagi otomatis…", "Coba sekarang", ::reloadFailedPage)
        // Alamat yang salah ketik harus bisa langsung dibetulkan.
        bar.visibility = View.VISIBLE
        retryLater()
    }

    private fun retryLater() {
        web.removeCallbacks(retryPage)
        web.postDelayed(retryPage, RETRY_MS)
    }

    private fun showTrouble(text: String, button: String, onClick: () -> Unit) {
        closeFullscreen()
        troubleText.text = text
        troubleButton.text = button
        onTroubleButton = onClick
        trouble.visibility = View.VISIBLE
        if (!address.hasFocus()) troubleButton.requestFocus()
    }

    private fun hideTrouble() {
        web.removeCallbacks(retryPage)
        if (trouble.visibility != View.VISIBLE) return
        trouble.visibility = View.GONE
        web.visibility = View.VISIBLE
        if (!address.hasFocus()) web.requestFocus()
    }

    private fun reloadFailedPage() {
        web.removeCallbacks(retryPage)
        pageFailed = false
        web.reload()
    }

    private fun hideBar(always: Boolean = false) {
        // Di layar sambutan kolom alamat adalah satu-satunya isi yang berguna.
        if (welcome.visibility == View.VISIBLE && !always) return
        val wasShown = bar.visibility == View.VISIBLE
        bar.visibility = View.GONE
        showMenuButton()
        if (wasShown) getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(address.windowToken, 0)
    }

    /** Remote memakai tombol Back yang ditahan; layar sentuh butuh tombol kecil. */
    private fun showMenuButton() {
        menuButton.visibility = if (web.isInTouchMode && bar.visibility == View.GONE) View.VISIBLE else View.GONE
    }

    private fun showBar() {
        bar.visibility = View.VISIBLE
        showMenuButton()
        address.requestFocus()
    }

    /** Dapat dipanggil halaman web mana pun, jadi hanya boleh berisi aksi yang tidak berbahaya. */
    private inner class PageBridge {
        @JavascriptInterface
        fun focusAddress() {
            runOnUiThread { if (web.hasFocus()) showBar() }
        }

        /**
         * Dikirim berkala selama video diputar, supaya screensaver TV tidak muncul di tengah film
         * dan posisinya (dalam detik) tercatat.
         */
        @JavascriptInterface
        fun watching(position: Double, duration: Double) {
            // Di sini, karena mengukurnya terlalu lama untuk thread utama.
            memoryLog.record()
            runOnUiThread {
                watchSpot.record(pageUrl, web.title.orEmpty().trim(), position, duration)
                web.keepScreenOn = true
                web.removeCallbacks(letSleep)
                web.postDelayed(letSleep, AWAKE_MS)
            }
        }

        /** Detik untuk melanjutkan video sepanjang [duration] di halaman ini, atau nol. */
        @JavascriptInterface
        fun resumeAt(duration: Double): Double = watchSpot.at(pageUrl, duration)
    }

    /** Tautan http:// dicoba lewat HTTPS. Situs yang terus mengalihkan balik ke http dihentikan. */
    private fun openAsHttps(url: String, isRedirect: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (isRedirect && url == lastUpgrade && now - lastUpgradeAt < 10_000) {
            Toast.makeText(this, "Situs ini tidak mendukung HTTPS", Toast.LENGTH_LONG).show()
            return
        }
        lastUpgrade = url
        lastUpgradeAt = now
        web.loadUrl(url)
    }

    /** Membuka lagi halaman yang mesinnya mati. Bila segera mati lagi, pengguna yang memutuskan supaya tidak berputar terus. */
    private fun reopen() {
        // Halaman yang mati sebelum tersambung belum punya alamat di WebView.
        val url = currentPage() ?: httpsUrlOrNull(pageUrl)
        val now = SystemClock.elapsedRealtime()
        val repeated = now - diedAt < RETRY_GAP_MS
        diedAt = now
        if (url == null) {
            intent.removeExtra(EXTRA_URL)
            recreate()
            return
        }
        intent.putExtra(EXTRA_WAIT, repeated)
        if (!repeated) Toast.makeText(this, "Halaman berhenti sendiri, dibuka lagi tanpa gambar. Putar filmnya untuk melanjutkan.", Toast.LENGTH_LONG).show()
        intent.putExtra(EXTRA_URL, url).putExtra(EXTRA_LIGHT, url)
        recreate()
    }

    /**
     * Tanpa ini WebView hanya mau memutar dalam beberapa detik setelah OK ditekan, dan tidak pernah di iframe yang baru
     * dimuat, sehingga situs yang lambat atau berganti episode berhenti di layar hitam.
     */
    private fun allowPlayback() {
        web.settings.mediaPlaybackRequiresUserGesture = false
    }

    private val letSleep = Runnable { web.keepScreenOn = false }

    private fun closeFullscreen() {
        val view = fullscreenView ?: return
        fullscreenView = null
        root.removeView(view)
        page.visibility = View.VISIBLE
        web.requestFocus()
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Halaman web mengenal Enter, bukan tombol OK remote.
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER && (fullscreenView != null || web.hasFocus())) {
            allowPlayback()
            return super.dispatchKeyEvent(
                KeyEvent(
                    event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_ENTER,
                    event.repeatCount, event.metaState, event.deviceId, event.scanCode, event.flags, event.source
                )
            )
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK && fullscreenView != null) {
            if (event.action == KeyEvent.ACTION_UP) closeFullscreen()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // Tekan singkat Back mundur satu halaman; menahannya memunculkan bilah alamat.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) {
            backPressed = true
            backHeld = false
        } else if (backPressed && !backHeld) {
            backHeld = true
            showBar()
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        val short = backPressed && !backHeld && !event.isCanceled
        backPressed = false
        if (short) if (web.canGoBack()) {
            pageFailed = false
            hideTrouble()
            web.goBack()
        } else finish()
        return true
    }

    override fun onPause() {
        web.removeCallbacks(retryPage)
        web.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        if (pageFailed) retryLater()
        if (welcome.visibility == View.VISIBLE) showSavedSites()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            web.destroy()
        }
        super.onDestroy()
    }
}
