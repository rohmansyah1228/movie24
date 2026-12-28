package id.tubapustaka.tubamovietv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import java.time.Duration

/** Bug yang ditemukan saat memeriksa versi 0.8.0. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BugHuntTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val site = Source("1", "Situs Uji", "https://a.invalid/id", SourceType.WEB)
    private val filmUrl = "https://a.invalid/play/9"

    @Before fun remoteMode() = touch(false)

    private fun touch(on: Boolean) = InstrumentationRegistry.getInstrumentation().setInTouchMode(on)
    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun waitForNetwork() = repeat(40) { Thread.sleep(25); idle() }
    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
    private fun Activity.all() = views(window.decorView)
    private fun Activity.web() = all().filterIsInstance<WebView>().single()
    private fun Activity.button(text: String) = all().filterIsInstance<TextView>().first { it.text.toString() == text }
    private fun Activity.card(title: String) = all().first { it.contentDescription == "$title, a.invalid" }
    private fun Activity.focusedCard() = window.currentFocus?.contentDescription?.toString()
    private fun Activity.menu() = all().first { it.contentDescription == "Tampilkan alamat dan tombol Simpan" }
    private fun json(vararg ids: Int, host: String = "a.invalid") = ids.joinToString(",", "[", "]") {
        """{"title":"Film $it","stream":"https://$host/play/$it","poster":"https://b.invalid/$it.jpg"}"""
    }
    private fun WebView.reply(json: String) = shadowOf(this).lastEvaluatedJavascriptCallback.onReceiveValue(json)
    private fun home() = Robolectric.buildActivity(MainActivity::class.java).setup()
    private fun browser(url: String?) = Robolectric.buildActivity(
        BrowserActivity::class.java, Intent().apply { url?.let { putExtra(BrowserActivity.EXTRA_URL, it) } }
    ).setup()
    private fun Activity.tap(x: Float, y: Float) = listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach {
        window.decorView.dispatchTouchEvent(MotionEvent.obtain(0, 0, it, x, y, 0))
    }
    /** Meniru ViewRootImpl saat jendela yang sudah terbuka berganti antara sentuhan dan remote. */
    private fun Activity.switchMode(touch: Boolean) {
        val info = View::class.java.getDeclaredField("mAttachInfo").apply { isAccessible = true }.get(window.decorView)!!
        info.javaClass.getDeclaredField("mInTouchMode").apply { isAccessible = true }.setBoolean(info, touch)
        val tree = window.decorView.viewTreeObserver
        tree.javaClass.getDeclaredMethod("dispatchOnTouchModeChanged", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(tree, touch)
        if (touch) web().dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0))
    }
    private fun request(url: String) = object : WebResourceRequest {
        override fun getUrl() = Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = true
        override fun hasGesture() = false
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun `01 film yang sudah terbaca tidak dibuang saat halaman macet`() {
        SourceStore(context).save(site)
        val home = home().get()
        idle(1_100); idle(2_100)
        home.web().reply(json(1, 2, 3, 4))
        idle(60_000)
        assertEquals(4, SiteFilmStore(context).films(site.url).size)
    }

    @Test fun `02 fokus tetap di baris situs saat daftarnya berganti`() {
        SourceStore(context).save(site)
        SiteFilmStore(context).save(site.url, SiteFilmLoader.parse(json(1, 2, 3, 4), site.url))
        val prefs = context.getSharedPreferences("movie24_site_films", Context.MODE_PRIVATE)
        prefs.edit().putString(site.url, prefs.getString(site.url, "")!!.replace(Regex("\"time\":\\d+"), "\"time\":1")).commit()
        val home = home().get()
        idle(100)
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
        home.card("Film 2").requestFocus()
        idle(1_100)
        repeat(3) {
            idle(2_100)
            home.all().filterIsInstance<WebView>().firstOrNull()?.reply(json(5, 6, 7, 8))
        }
        waitForNetwork()
        assertEquals(listOf("Film 5", "Film 6"), SiteFilmStore(context).films(site.url).take(2).map { it.title })
        assertEquals("Film 6, a.invalid", home.focusedCard())
    }

    @Test fun `03 situs yang mengalihkan ke alamat lain tetap terbaca`() {
        SourceStore(context).save(site)
        val home = home().get()
        idle(1_100)
        home.web().loadUrl("https://m.a.invalid/")
        repeat(3) {
            idle(2_100)
            home.all().filterIsInstance<WebView>().firstOrNull()?.reply(json(1, 2, 3, 4, host = "m.a.invalid"))
        }
        assertEquals(4, SiteFilmStore(context).films(site.url).size)
    }

    @Test fun `04 judul film satu tingkat bukan halaman depan`() {
        assertFalse(isFrontPage("https://a.invalid/laskar-pelangi/"))
        assertFalse(isFrontPage("https://a.invalid/inception"))
        listOf("https://a.invalid", "https://a.invalid/id", "https://a.invalid/en-US/", "https://a.invalid/films/").forEach { assertTrue(it, isFrontPage(it)) }
    }

    @Test fun `05 membuka lagi halaman tanpa sampul tidak mengganti gambar yang sudah benar`() {
        val good = "https://b.invalid/bagus.jpg"
        SourceStore(context).save(Source("2", "Film", filmUrl, SourceType.PAGE, good))
        val browser = browser(filmUrl).get()
        idle()
        val web = browser.web()
        val callbacks = shadowOf(web)
        web.webViewClient.onPageFinished(web, filmUrl)
        // Panggilan pertama milik pembaca sampul, yang terakhir memasang navigasi.
        assertNotNull(callbacks.lastEvaluatedJavascript)
        val method = BrowserActivity::class.java.getDeclaredMethod("refreshSavedImage").apply { isAccessible = true }
        method.invoke(browser)
        web.reply("""{"title":"Film","image":"","stale":false,"shown":"https://b.invalid/iklan.jpg"}""")
        waitForNetwork()
        assertEquals(good, SourceStore(context).all().single().imageUrl)
    }

    @Test fun `06 halaman tersimpan walau browser langsung ditutup`() {
        val controller = browser(filmUrl)
        val browser = controller.get()
        idle()
        browser.web().let { it.webViewClient.onPageFinished(it, filmUrl) }
        browser.button("Simpan").performClick()
        browser.web().reply("""{"title":"Film Bagus","image":"https://b.invalid/1.jpg","stale":false,"shown":""}""")
        controller.pause().stop().destroy()
        waitForNetwork()
        assertEquals(listOf("Film Bagus"), SourceStore(context).all().map { it.name })
        assertEquals("https://b.invalid/1.jpg", SourceStore(context).all().single().imageUrl)
    }

    @Test fun `07 menyimpan film tidak memindahkan fokus dari baris situs`() {
        SourceStore(context).save(site)
        SiteFilmStore(context).save(site.url, SiteFilmLoader.parse(json(1, 2, 3, 4), site.url))
        val controller = home()
        val home = controller.get()
        idle(100)
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
        home.card("Film 3").requestFocus()
        controller.pause()
        SourceStore(context).save(Source("2", "Film Simpanan", filmUrl, SourceType.PAGE))
        controller.resume()
        waitForNetwork()
        assertEquals("Film 3, a.invalid", home.focusedCard())
    }

    @Test fun `08 tombol titik tiga mengikuti perpindahan antara sentuhan dan remote`() {
        val browser = browser(filmUrl).get()
        idle()
        assertFalse(browser.menu().isShown)
        browser.switchMode(touch = true)
        assertTrue("layar disentuh, tombol harus ada", browser.menu().isShown)
        browser.switchMode(touch = false)
        assertFalse("remote dipakai, tombol tidak perlu", browser.menu().isShown)
    }

    @Test fun `09 pengalihan lewat http dinaikkan ke https`() {
        SourceStore(context).save(site)
        val home = home().get()
        idle(1_100)
        val web = home.web()
        assertTrue(web.webViewClient.shouldOverrideUrlLoading(web, request("http://www.a.invalid/")))
        assertEquals("https://www.a.invalid/", shadowOf(web).lastLoadedUrl)
    }

    @Test fun `10 film tersimpan tidak berubah menjadi situs saat jenisnya diputar balik`() {
        SourceStore(context).save(Source("2", "Film", filmUrl, SourceType.PAGE, "https://b.invalid/1.jpg"))
        val settings = Robolectric.buildActivity(SourceSettingsActivity::class.java).setup().get()
        settings.button("Ubah").performClick()
        val typeButton = settings.all().filterIsInstance<TextView>().first { it.text.startsWith("Jenis:") }
        val first = typeButton.text.toString()
        assertFalse("jenis film terlihat sama dengan situs", first == "Jenis: Situs web")
        repeat(3) { typeButton.performClick() }
        assertEquals(first, typeButton.text.toString())
        settings.button("Simpan perubahan").performClick()
        assertEquals(SourceType.PAGE, SourceStore(context).all().single().type)
    }

    @Test fun `11 sentuhan di beranda tidak menembus ke situs tersembunyi`() {
        touch(true)
        SourceStore(context).save(site)
        val home = home().get()
        idle(1_100)
        var touched = false
        // WebView tiruan Robolectric berukuran 0, jadi lapisannya diwakili View biasa.
        val layer = View(home).apply { setOnTouchListener { _, _ -> touched = true; false } }
        (home.web().parent as ViewGroup).addView(layer, 1, ViewGroup.LayoutParams(-1, -1))
        idle(100)
        home.tap(1500f, 200f)
        assertFalse(touched)
    }

    @Test fun `12 menyentuh layar sambutan tidak menutup kolom alamat`() {
        touch(true)
        val browser = browser(null).get()
        idle()
        // Lapisan sambutan tidak menahan sentuhan, jadi sentuhan sampai ke WebView di bawahnya.
        browser.web().dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0))
        assertTrue(browser.all().filterIsInstance<EditText>().first().isShown)
    }

    @Test fun `13 alamat dengan tanda khusus tetap diterima`() {
        assertEquals("https://a.invalid/f?x=1%7C2", httpsUrlOrNull("https://a.invalid/f?x=1|2"))
        assertEquals("https://a.invalid/100%25.jpg", httpsUrlOrNull("https://a.invalid/100%.jpg"))
        assertEquals("https://a.invalid/a%20b?c=%7B1%7D", httpsUrlOrNull("https://a.invalid/a%20b?c={1}"))
    }

    @Test fun `14 tombol coba lagi memindahkan fokus ke film yang datang`() {
        // Pembanding: baris situs yang gagal lalu berhasil dibaca saat beranda dibuka lagi.
        SourceStore(context).save(site)
        val controller = home()
        val home = controller.get()
        idle(1_100)
        repeat(9) { idle(2_100); home.all().filterIsInstance<WebView>().firstOrNull()?.let { if (!shadowOf(it).lastEvaluatedJavascript.startsWith("scrollBy")) it.reply("[]") } }
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN))
        home.button("Buka situs").requestFocus()
        controller.pause().resume()
        idle(1_100)
        repeat(3) { idle(2_100); home.all().filterIsInstance<WebView>().firstOrNull()?.reply(json(1, 2, 3, 4)) }
        waitForNetwork()
        assertTrue("fokus di ${home.window.currentFocus}", home.focusedCard()?.startsWith("Film ") == true)
        assertFalse(home.window.currentFocus is RecyclerView)
    }

    @Test fun `15 remote tidak menutup kolom alamat di layar sambutan`() {
        val browser = browser(null).get()
        idle()
        browser.web().onFocusChangeListener.onFocusChange(browser.web(), true)
        assertTrue(browser.all().filterIsInstance<EditText>().first().isShown)
    }

    @Test fun `16 fokus di ujung baris panjang tetap di baris itu dan ringkasannya ikut berganti`() {
        SourceStore(context).save(site)
        SiteFilmStore(context).save(site.url, SiteFilmLoader.parse(json(*IntArray(20) { it + 1 }), site.url))
        val prefs = context.getSharedPreferences("movie24_site_films", Context.MODE_PRIVATE)
        prefs.edit().putString(site.url, prefs.getString(site.url, "")!!.replace(Regex("\"time\":\\d+"), "\"time\":1")).commit()
        val home = home().get()
        idle(100)
        home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
        val list = home.card("Film 1").parent as RecyclerView
        list.scrollToPosition(14); idle(100)
        home.card("Film 15").requestFocus()
        idle(1_100)
        // Film yang sedang dipilih masih ada, tetapi pindah tempat.
        repeat(3) { idle(2_100); home.all().filterIsInstance<WebView>().firstOrNull()?.reply(json(31, 32, 15, 33, 34)) }
        waitForNetwork()
        assertEquals("Film 15, a.invalid", home.focusedCard())
        assertEquals("Film 15", home.all().filterIsInstance<TextView>().first { it.textSize > 60 }.text.toString())
    }

    @Test fun `17 beranda ikut berganti saat sampul diperbaiki di latar`() {
        SourceStore(context).save(Source("2", "Film", filmUrl, SourceType.PAGE, "https://b.invalid/logo.jpg"))
        val home = home().get()
        idle(100)
        SourceStore(context).save(Source("2", "Film Betul", filmUrl, SourceType.PAGE, "https://b.invalid/1.jpg"))
        waitForNetwork()
        assertTrue(home.all().any { it.contentDescription == "Film Betul, a.invalid" })
    }
}
