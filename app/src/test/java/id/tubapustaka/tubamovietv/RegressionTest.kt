package id.tubapustaka.tubamovietv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RegressionTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun remoteMode() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    @Before fun forgetDeaths() { BrowserActivity.diedAt = -60_000L }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun waitForNetwork() = repeat(20) { Thread.sleep(50); idle() }
    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
    private fun Activity.all() = views(window.decorView)
    private fun Activity.button(text: String) = all().filterIsInstance<TextView>().first { it.text.toString() == text }
    private fun View.pixels(): IntArray {
        val bitmap = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(bitmap))
        val (x, y) = IntArray(2).also(::getLocationInWindow)
        return IntArray(width * height).also {
            bitmap.getPixels(it, 0, width, x, y, width, height)
            assertTrue("gambar kosong", it.toSet().size > 1)
        }
    }

    @Test fun `nilai null di katalog bukan teks null`() {
        val movies = Catalog.parse(
            """[{"title":"A","genre":null,"description":null,"poster":null,"stream":"https://a.invalid/1.mp4"},
                {"title":null,"stream":"https://a.invalid/2.mp4"}]"""
        )
        assertEquals(listOf(Movie("A", "", "", "https://a.invalid/1.mp4")), movies)
    }

    @Test fun `alamat katalog dengan spasi tetap diterima`() {
        val movies = Catalog.parse("""[{"title":"A","stream":"https://a.invalid/film satu.mp4"}]""")
        assertEquals(listOf("https://a.invalid/film%20satu.mp4"), movies.map { it.streamUrl })
    }

    @Test fun `keyboard ditutup setelah alamat dibuka`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java).setup().get()
        val address = browser.all().filterIsInstance<EditText>().first()
        val ime = browser.getSystemService(InputMethodManager::class.java)
        ime.showSoftInput(address, 0)
        assertTrue(shadowOf(ime).isSoftInputVisible)
        address.setText("a.invalid")
        address.onEditorAction(EditorInfo.IME_ACTION_GO)
        assertFalse(shadowOf(ime).isSoftInputVisible)
    }

    @Test fun `fokus bilah alamat browser terlihat`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java).setup().get()
        idle()
        val go = browser.button("Buka")
        val address = browser.all().filterIsInstance<EditText>().first()
        address.isCursorVisible = false
        address.requestFocus()
        val addressFocused = address.pixels()
        val goNormal = go.pixels()
        go.requestFocus()
        assertFalse("Buka", goNormal.contentEquals(go.pixels()))
        assertFalse("alamat", addressFocused.contentEquals(address.pixels()))
    }

    @Test fun `halaman web bertahan saat remote bluetooth tersambung ulang`() {
        val controller = Robolectric.buildActivity(
            BrowserActivity::class.java,
            Intent().putExtra(BrowserActivity.EXTRA_URL, "https://a.invalid")
        ).setup()
        val before = controller.get().all().filterIsInstance<WebView>().single()
        controller.configurationChange(Configuration(context.resources.configuration).apply {
            keyboard = Configuration.KEYBOARD_QWERTY
            navigation = Configuration.NAVIGATION_DPAD
        })
        assertSame(before, controller.get().all().filterIsInstance<WebView>().single())
    }

    @Test fun `berbagi P2P mengikuti RAM perangkat dan bisa diubah`() {
        val memory = shadowOf(context.getSystemService(android.app.ActivityManager::class.java))
        fun ram(bytes: Long) = memory.setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = bytes })
        ram(4_000_000_000)
        assertTrue(P2p(context).allowed)
        ram(1_900_000_000)
        assertFalse(P2p(context).allowed)
        val settings = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        settings.all().filterIsInstance<TextView>().single { it.text == "Berbagi P2P: mati" }.performClick()
        assertTrue(settings.shownTexts().contains("Berbagi P2P: nyala"))
        assertTrue(P2p(context).allowed)
    }

    @Test fun `perangkat ber-RAM kecil membatasi simpanan film`() {
        val memory = shadowOf(context.getSystemService(android.app.ActivityManager::class.java))
        fun script(bytes: Long): String {
            memory.setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = bytes })
            val web = Robolectric.buildActivity(BrowserActivity::class.java).setup().get().all().filterIsInstance<WebView>().single()
            web.webViewClient.onPageFinished(web, "https://a.invalid/film/1")
            return shadowOf(web).lastEvaluatedJavascript
        }
        assertTrue(script(1_500_000_000).contains("const SMALL_MEMORY = true;"))
        assertTrue(script(4_000_000_000).contains("const SMALL_MEMORY = false;"))
    }

    @Test fun `memori terburuk selama menonton tertulis di pengaturan`() {
        val memory = shadowOf(context.getSystemService(android.app.ActivityManager::class.java))
        fun free(mb: Long) = memory.setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 1500 * 1_048_576L; availMem = mb * 1_048_576L })
        assertEquals(null, MemoryLog(context).describe())
        val log = MemoryLog(context)
        listOf(600L to 90L, 250L to 140L, 400L to 120L).forEach { (free, used) -> free(free); log.record(used) }
        val settings = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val note = "Tontonan terakhir: aplikasi paling banyak 140 MB, RAM kosong paling sedikit 250 dari 1500 MB."
        assertTrue("${settings.shownTexts()}", settings.shownTexts().contains(note))
    }

    @Test fun `browser tidak ikut mati saat proses halaman mati`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java).setup().get()
        val web = browser.all().filterIsInstance<WebView>().single()
        assertTrue(web.webViewClient.onRenderProcessGone(web, null))
        assertFalse(browser.isFinishing)
    }

    private fun Activity.shownTexts() = all().filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }

    @Test fun `internet putus menampilkan pesan lalu halaman dicoba lagi sendiri`() {
        val url = "https://a.invalid/film/1"
        val browser = Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, url)).setup().get()
        val web = browser.all().filterIsInstance<WebView>().single()
        val client = web.webViewClient
        idle()
        browser.leaveAddress()
        browser.showLoadError(android.webkit.WebViewClient.ERROR_HOST_LOOKUP)
        client.onPageFinished(web, url)
        idle()
        assertTrue("${browser.shownTexts()}", browser.shownTexts().any { it.startsWith("Internet terputus") })
        assertEquals("Coba sekarang", (browser.window.currentFocus as TextView).text.toString())
        val before = shadowOf(web).reloadInvocations
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6))
        assertEquals(before + 1, shadowOf(web).reloadInvocations)
        browser.showLoadError(android.webkit.WebViewClient.ERROR_CONNECT)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6))
        assertEquals(before + 2, shadowOf(web).reloadInvocations)
        client.onPageFinished(web, url)
        idle()
        assertFalse("pesan hilang setelah halaman terbuka", browser.shownTexts().any { it.startsWith("Internet terputus") })
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(60))
        assertEquals("tidak dimuat ulang lagi", before + 2, shadowOf(web).reloadInvocations)
    }

    /** WebView tiruan selalu menolak fokus, sehingga fokus jatuh ke kolom alamat. Di TV, halamannya yang terpilih. */
    private fun BrowserActivity.leaveAddress() {
        val web = all().filterIsInstance<WebView>().single()
        assertFalse("tiruannya kini bisa fokus, fungsi ini tidak perlu lagi", web.requestFocus())
        all().first { it is TextView && it.text.toString() == "Buka" }.requestFocus()
        assertFalse(all().filterIsInstance<EditText>().single().isFocused)
    }

    private class Failed(val controller: org.robolectric.android.controller.ActivityController<BrowserActivity>) {
        val browser: BrowserActivity = controller.get()
        val web: WebView = find(browser.window.decorView)!!
        private fun find(view: View): WebView? = view as? WebView
            ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(seconds))
    }

    private fun offline(url: String = "https://a.invalid/film/1") = Failed(
        Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, url)).setup()
    ).apply {
        idle()
        browser.leaveAddress()
        browser.showLoadError(android.webkit.WebViewClient.ERROR_HOST_LOOKUP)
        web.webViewClient.onPageFinished(web, url)
        idle()
    }

    @Test fun `Back dari pesan internet putus langsung membuka halaman sebelumnya`() {
        val page = offline()
        shadowOf(page.web).pushEntryToHistory("https://a.invalid/")
        shadowOf(page.web).pushEntryToHistory("https://a.invalid/film/1")
        assertTrue(page.web.canGoBack())
        page.browser.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        page.browser.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        page.web.webViewClient.onPageFinished(page.web, "https://a.invalid/")
        idle()
        assertFalse("${page.browser.shownTexts()}", page.browser.shownTexts().any { it.startsWith("Internet terputus") })
        page.pass(30)
        assertEquals(0, shadowOf(page.web).reloadInvocations)
    }

    @Test fun `Wi-Fi yang berganti jaringan dianggap internet putus`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, "https://a.invalid/x")).setup().get()
        browser.showLoadError(android.webkit.WebViewClient.ERROR_UNKNOWN, "net::ERR_NETWORK_CHANGED")
        assertTrue(browser.shownTexts().any { it.startsWith("Internet terputus") })
    }

    @Test fun `alamat bisa diketik selagi halaman tidak terhubung`() {
        val page = offline("https://alamat-salah.invalid/")
        val address = page.browser.all().filterIsInstance<EditText>().single()
        assertTrue("bilah alamat tampak", address.isShown)
        address.requestFocus()
        page.pass(20)
        page.browser.showLoadError(android.webkit.WebViewClient.ERROR_HOST_LOOKUP)
        idle()
        assertTrue("fokus direbut", address.isFocused)
        assertEquals("tidak dimuat ulang selagi mengetik", 0, shadowOf(page.web).reloadInvocations)
    }

    @Test fun `percobaan ulang berhenti selama aplikasi di latar belakang`() {
        val page = offline()
        page.controller.pause()
        page.pass(30)
        assertEquals(0, shadowOf(page.web).reloadInvocations)
        page.controller.resume()
        page.pass(6)
        assertEquals(1, shadowOf(page.web).reloadInvocations)
    }

    @Test fun `halaman yang mati sebelum selesai dibuka tetap dibuka lagi`() {
        val url = "https://a.invalid/film/9"
        android.os.SystemClock.setCurrentTimeMillis(30_000_000)
        val browser = Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, url)).setup().get()
        val web = browser.all().filterIsInstance<WebView>().single()
        web.loadUrl("about:blank") // Seperti WebView asli, yang belum punya alamat sebelum halamannya tersambung.
        web.webViewClient.onRenderProcessGone(web, null)
        idle()
        assertEquals(url, browser.intent.getStringExtra(BrowserActivity.EXTRA_URL))
    }

    @Test fun `film di situs muncul di lanjutkan menonton`() {
        val url = "https://a.invalid/film/7"
        val browser = Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, url)).setup().get()
        val web = browser.all().filterIsInstance<WebView>().single()
        shadowOf(web).getJavascriptInterface("TubaTV").call("watching", 1500.0, 6000.0)
        idle()
        assertEquals(url, WatchSpot(context).last()?.first?.streamUrl)
        WatchSpot(context).record(url, "Film Tujuh", 1500.0, 6000.0)
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        val card = home.all().first { it.contentDescription == "Film Tujuh, a.invalid" }
        card.performClick()
        assertEquals(url, shadowOf(home).nextStartedActivity.getStringExtra(BrowserActivity.EXTRA_URL))
        card.performLongClick()
        idle()
        assertFalse(home.all().any { it.isShown && it.contentDescription == "Film Tujuh, a.invalid" })
    }

    @Test fun `halaman dibuka lagi setelah proses halaman mati di tengah film`() {
        val url = "https://a.invalid/film/1"
        val controller = Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, "https://a.invalid")).setup()
        val browser = controller.get()
        val web = browser.all().filterIsInstance<WebView>().single()
        web.loadUrl(url)
        android.os.SystemClock.setCurrentTimeMillis(10_000_000)
        web.webViewClient.onRenderProcessGone(web, null)
        idle()
        assertFalse("browser ditutup", browser.isFinishing)
        assertEquals(url, browser.intent.getStringExtra(BrowserActivity.EXTRA_URL))
        val settings = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        assertTrue(settings.all().filterIsInstance<TextView>().any { it.text.startsWith("Terakhir berhenti") })

        // Halaman yang langsung mati lagi tidak boleh berputar terus, tetapi juga tidak boleh melempar ke beranda.
        val again = Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, url)).setup().get()
        val second = again.all().filterIsInstance<WebView>().single()
        second.webViewClient.onRenderProcessGone(second, null)
        idle()
        assertFalse(again.isFinishing)
        val third = Robolectric.buildActivity(BrowserActivity::class.java, again.intent).setup().get()
        idle()
        assertTrue("${third.shownTexts()}", third.shownTexts().any { it.startsWith("Memori TV penuh") })
        val fresh = third.all().filterIsInstance<WebView>().single()
        assertEquals("belum dimuat", null, shadowOf(fresh).lastLoadedUrl)
        (third.window.currentFocus as TextView).performClick()
        idle()
        assertEquals(url, shadowOf(fresh).lastLoadedUrl)
        assertFalse(third.shownTexts().any { it.startsWith("Memori TV penuh") })
    }

    @Test fun `layar tetap menyala selama halaman memutar video`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, "https://a.invalid")).setup().get()
        val web = browser.all().filterIsInstance<WebView>().single()
        val bridge = shadowOf(web).getJavascriptInterface("TubaTV")
        assertFalse(web.keepScreenOn)
        bridge.call("watching", 100.0, 6000.0)
        idle()
        assertTrue(web.keepScreenOn)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(70))
        assertFalse("tetap menyala walau video berhenti", web.keepScreenOn)
    }

    private fun Any.call(name: String, vararg values: Double): Any? =
        javaClass.getDeclaredMethod(name, *Array(values.size) { Double::class.javaPrimitiveType!! })
            .apply { isAccessible = true }.invoke(this, *values.toTypedArray())

    @Test fun `halaman film boleh langsung memutar dan halaman depan setelah OK ditekan`() {
        fun open(url: String) = Robolectric.buildActivity(BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, url)).setup().get()
        fun Activity.locked() = all().filterIsInstance<WebView>().single().settings.mediaPlaybackRequiresUserGesture
        assertFalse(open("https://a.invalid/film/1").locked())
        val front = open("https://a.invalid/")
        idle()
        assertTrue(front.locked())
        front.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("tombol arah bukan persetujuan", front.locked())
        // WebView tiruan tidak bisa menerima fokus, jadi OK ditekan lewat tampilan layar penuhnya.
        front.all().filterIsInstance<WebView>().single().webChromeClient!!.onShowCustomView(View(front)) {}
        front.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(front.locked())
    }

    @Test fun `beranda melepas semua gambar selama browser dibuka`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val home = controller.get()
        idle()
        fun pictures() = home.all().filterIsInstance<PosterView>().count { (it.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap != null }
        val before = pictures()
        assertTrue("gambar: $before", before > 2)
        val focused = home.window.currentFocus
        home.all().first { it is TextView && it.text.toString() == "Buka browser" }.performClick()
        controller.pause().stop()
        idle()
        assertEquals(0, pictures())
        controller.restart().start().resume()
        idle()
        assertEquals("gambar kembali", before, pictures())
        assertSame("fokus tetap", focused, home.window.currentFocus)
    }

    @Test fun `film dilanjutkan dan halaman diringankan setelah mesinnya mati`() {
        val url = "https://a.invalid/film/7"
        fun open(intent: Intent) = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup().get()
        fun Activity.web() = all().filterIsInstance<WebView>().single()
        fun Activity.bridge() = shadowOf(web()).getJavascriptInterface("TubaTV")
        android.os.SystemClock.setCurrentTimeMillis(20_000_000)
        val browser = open(Intent().putExtra(BrowserActivity.EXTRA_URL, url))
        assertFalse(browser.web().settings.blockNetworkImage)
        browser.bridge().call("watching", 1500.0, 6000.0)
        idle()
        browser.bridge().call("watching", 5.0, 6000.0) // Awal film tidak menghapus catatan.
        browser.bridge().call("watching", 90.0, 120.0) // Iklan tidak dicatat.
        browser.bridge().call("watching", 90.0, Double.POSITIVE_INFINITY) // Siaran langsung juga tidak.
        idle()
        browser.web().webViewClient.onRenderProcessGone(browser.web(), null)
        idle()

        val again = open(browser.intent)
        assertTrue("gambar halaman ditahan", again.web().settings.blockNetworkImage)
        assertEquals(1500.0, again.bridge().call("resumeAt", 6000.4))
        assertEquals("server lain, panjangnya berselisih sedikit", 1500.0, again.bridge().call("resumeAt", 6020.0))
        assertEquals("selisihnya terlalu besar", 0.0, again.bridge().call("resumeAt", 6060.0))
        assertEquals("video lain", 0.0, again.bridge().call("resumeAt", 3000.0))
        again.web().loadUrl("https://a.invalid/film/8")
        again.web().webViewClient.doUpdateVisitedHistory(again.web(), "https://a.invalid/film/8", false)
        assertFalse(again.web().settings.blockNetworkImage)
        assertEquals("halaman lain", 0.0, again.bridge().call("resumeAt", 6000.0))

        // Dibuka lagi dari beranda, juga setelah aplikasinya sendiri mati.
        val later = open(Intent().putExtra(BrowserActivity.EXTRA_URL, url))
        assertFalse(later.web().settings.blockNetworkImage)
        assertEquals(1500.0, later.bridge().call("resumeAt", 6000.0))
        later.bridge().call("watching", 5900.0, 6000.0)
        idle()
        assertEquals("film sudah selesai", 0.0, later.bridge().call("resumeAt", 6000.0))
    }

    @Test fun `kartu terfokus tetap terlihat setelah baris katalog berubah tinggi`() {
        val store = SourceStore(context)
        repeat(8) { store.save(Source("$it", "K$it", "https://localhost:1/$it.json", SourceType.CATALOG)) }
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        waitForNetwork()
        assertTrue(home.all().filterIsInstance<TextView>().any { it.text.endsWith("gagal dimuat") })
        val focused = home.window.currentFocus!!
        val visible = Rect()
        assertTrue(focused.getGlobalVisibleRect(visible))
        assertTrue("terlihat ${visible.height()} dari ${focused.height}", visible.height() >= focused.height)
    }

    @Test fun `hapus riwayat di tengah menjaga fokus di baris riwayat`() {
        val history = HistoryStore(context)
        (1..3).forEach { history.record(Movie("Film $it", "", "", "https://a.invalid/$it.mp4"), 40_000, 100_000) }
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        val middle = home.all().first { it.contentDescription == "Film 2" }
        middle.requestFocus()
        middle.performLongClick()
        waitForNetwork()
        assertEquals(2, history.all().size)
        val focus = home.window.currentFocus?.contentDescription
        assertTrue("fokus: $focus", focus == "Film 1" || focus == "Film 3")
    }

    @Test fun `fokus kembali ke ubin tambah setelah sumber ditambah`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val home = controller.get()
        idle()
        home.all().last { it is TextView && it.text.toString() == "Tambah situs" }.requestFocus()
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN))
        controller.pause().stop()
        SourceStore(context).save(Source("1", "Web", "https://a.invalid", SourceType.WEB))
        controller.restart().start().resume()
        idle()
        assertEquals("Tambah situs", (home.window.currentFocus as? TextView)?.text?.toString())
    }

    @Test fun `poster kartu yang sudah lewat tidak diunduh`() {
        val connections = AtomicInteger()
        ServerSocket(0, 50, InetAddress.getByName("localhost")).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    while (true) {
                        val socket = server.accept()
                        connections.incrementAndGet()
                        thread(isDaemon = true) { Thread.sleep(150); socket.close() }
                    }
                }
            }
            val view = ImageView(context)
            repeat(30) { Posters.into(view, "https://localhost:${server.localPort}/$it.png", 100) }
            Thread.sleep(3_000)
        }
        assertTrue("koneksi: $connections", connections.get() in 1..10)
    }

    @Test fun `tombol kanan di ujung baris tidak pindah ke baris lain`() {
        HistoryStore(context).record(Movie("Film 1", "", "", "https://a.invalid/1.mp4"), 40_000, 100_000)
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        val card = home.window.currentFocus!!
        assertEquals("Film 1", card.contentDescription)
        listOf(View.FOCUS_RIGHT, View.FOCUS_LEFT).forEach { direction ->
            assertSame(card, card.focusSearch(direction) ?: card)
        }
    }

    @Test fun `tautan http dinaikkan ke https tanpa berputar terus`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java).setup().get()
        val web = browser.all().filterIsInstance<WebView>().single()
        fun open(url: String, redirect: Boolean = false) =
            web.webViewClient.shouldOverrideUrlLoading(web, request(url, redirect))
        assertTrue(open("http://a.invalid/x?y=1"))
        assertEquals("https://a.invalid/x?y=1", shadowOf(web).lastLoadedUrl)
        web.loadUrl("https://b.invalid")
        assertTrue(open("http://a.invalid/x?y=1", redirect = true))
        assertEquals("https://b.invalid", shadowOf(web).lastLoadedUrl)
        assertFalse(open("https://a.invalid"))
        assertTrue(open("intent://a.invalid"))
    }

    private fun request(url: String, redirect: Boolean) = object : WebResourceRequest {
        override fun getUrl() = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = redirect
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun `alamat panjang tidak mempersempit halaman`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java).setup().get()
        idle()
        val web = browser.all().filterIsInstance<WebView>().single()
        val address = browser.all().filterIsInstance<EditText>().first()
        // WebView tiruan selalu berukuran nol; yang diukur adalah ruang yang disediakan untuknya.
        val space = web.parent as View
        val height = space.height
        browser.button("Buka").requestFocus()
        web.loadUrl("https://a.invalid/?q=" + "abc".repeat(300))
        web.webViewClient.onPageFinished(web, web.url)
        address.requestFocus()
        idle()
        assertTrue(address.text.startsWith("https://a.invalid"))
        assertTrue("tinggi $height", height > 0)
        assertEquals(1, address.lineCount)
        assertEquals(height, space.height)
    }

    @Test fun `menahan Back memunculkan bilah alamat tanpa mundur`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java).setup().get()
        val web = browser.all().filterIsInstance<WebView>().single()
        listOf("1", "2", "3").forEach { shadowOf(web).pushEntryToHistory("https://a.invalid/$it") }
        (0..5).forEach {
            browser.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, it))
        }
        browser.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        assertEquals("https://a.invalid/3", web.url)
        assertTrue(browser.all().filterIsInstance<EditText>().first().isFocused)
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach {
            browser.dispatchKeyEvent(KeyEvent(it, KeyEvent.KEYCODE_BACK))
        }
        assertTrue(web.canGoForward())
        assertFalse(browser.isFinishing)
    }

    @Test fun `OK dua kali tidak membuka dua pemutar`() {
        val info = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES).activities!!
        listOf("PlayerActivity", "BrowserActivity", "SourceSettingsActivity").forEach { name ->
            assertEquals(name, ActivityInfo.LAUNCH_SINGLE_TOP, info.first { it.name.endsWith(name) }.launchMode)
        }
    }

    @Test fun `bilah alamat sembunyi saat menelusuri dan kembali saat halaman gagal`() {
        val browser = Robolectric.buildActivity(
            BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, "https://a.invalid")
        ).setup().get()
        idle()
        val web = browser.all().filterIsInstance<WebView>().single()
        val address = browser.all().filterIsInstance<EditText>().first()
        // WebView tiruan Robolectric tidak bisa difokuskan, jadi pemberitahuannya dikirim langsung.
        web.onFocusChangeListener.onFocusChange(web, true)
        assertFalse(address.isShown)
        web.webViewClient.onReceivedError(web, request("https://a.invalid", false), null)
        idle()
        assertTrue(address.isShown)
        assertTrue(address.isFocused)
    }

    @Test fun `judul baris yang terfokus ikut terlihat`() {
        repeat(3) { SourceStore(context).save(Source("$it", "K$it", "https://localhost:1/$it.json", SourceType.CATALOG)) }
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        waitForNetwork()
        val visible = Rect()
        fun checkHeading() {
            val heading = home.button("Film gratis")
            assertTrue(heading.getGlobalVisibleRect(visible))
            assertEquals(heading.height, visible.height())
        }
        checkHeading()
        home.all().last { it is TextView && it.text.toString() == "Tambah situs" }.requestFocus()
        waitForNetwork()
        checkHeading()
    }

    @Test fun `film gratis di riwayat tetap memakai poster bawaan`() {
        FreeMovies.all.forEach { movie ->
            HistoryStore(context).record(movie, 40_000, 100_000)
            assertEquals(FreeMovies.posterOf(movie), FreeMovies.posterOf(HistoryStore(context).all().first().movie))
        }
        assertEquals(3, FreeMovies.all.mapNotNull(FreeMovies::posterOf).toSet().size)
    }

    @Test fun `halaman yang disimpan dari browser tampil dan bisa dihapus di beranda`() {
        val browser = Robolectric.buildActivity(
            BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, "https://a.invalid/drama/1")
        ).setup().get()
        val web = browser.all().filterIsInstance<WebView>().single()
        web.webViewClient.onPageFinished(web, web.url)
        browser.button("Simpan").performClick()
        // Logo situs diperiksa lewat jaringan, yang di sini selalu gagal.
        shadowOf(web).lastEvaluatedJavascriptCallback
            .onReceiveValue("""{"title":" Drama \n Satu ","image":"https://a.invalid/1.jpg"}""")
        waitForNetwork()
        browser.button("Tersimpan")
        val saved = SourceStore(context).all().single()
        assertEquals(listOf("Drama Satu", "https://a.invalid/drama/1", "https://a.invalid/1.jpg"), listOf(saved.name, saved.url, saved.imageUrl))

        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        val card = home.all().first { it.contentDescription == "Drama Satu, a.invalid" }
        card.performClick()
        val next = shadowOf(home).nextStartedActivity
        assertEquals(BrowserActivity::class.java.name, next.component?.className)
        assertEquals("https://a.invalid/drama/1", next.getStringExtra(BrowserActivity.EXTRA_URL))
        card.performLongClick()
        idle()
        assertTrue(SourceStore(context).all().isEmpty())
    }

    @Test fun `nama situs dibuang dari judul halaman`() {
        fun title(text: String, url: String) = SavedPage.parse(org.json.JSONObject().put("title", text).toString(), url).title
        assertEquals("Aku dan Masa Mudaku EP1", title("Aku dan Masa Mudaku EP1 | WeTV", "https://wetv.vip/id/play/1"))
        assertEquals("Big Buck Bunny : Free Download", title("Big Buck Bunny : Free Download : Internet Archive", "https://archive.org/details/x"))
        assertEquals("Spider-Man - Bagian 2", title("Spider-Man - Bagian 2", "https://wetv.vip/x"))
        val image = SavedPage.parse("""{"title":"A","image":"https://a.invalid/1?f=webp&amp;r=us"}""", "https://a.invalid").imageUrl
        assertEquals("https://a.invalid/1?f=webp&r=us", image)
    }

    @Test fun `data halaman yang rusak tetap bisa disimpan`() {
        listOf(null, "null", "\"teks\"", "{", """{"title":"","image":"javascript:x"}""").forEach {
            assertEquals(SavedPage("a.invalid", null), SavedPage.parse(it, "https://www.a.invalid/x"))
        }
    }

    /** Ukuran layar HP pada tangkapan layar pengguna. */
    @Config(qualifiers = "w833dp-h385dp-land-xhdpi")
    @Test fun `beranda di HP terisi tanpa remote dan satu baris film utuh`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        assertTrue(home.all().filterIsInstance<TextView>().any { it.isShown && it.textSize > 60 && it.text == "Sintel" })
        val visible = Rect()
        val card = home.all().first { it.contentDescription?.startsWith("Sintel") == true }
        assertTrue(card.getGlobalVisibleRect(visible))
        assertEquals(card.height, visible.height())
    }
}
