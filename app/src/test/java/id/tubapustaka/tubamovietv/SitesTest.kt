package id.tubapustaka.tubamovietv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** Film dari situs web di beranda. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SitesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val site = Source("1", "Situs Uji", "https://www.a.invalid/id", SourceType.WEB)
    private val page = """[
        {"title":"Drama Satu","stream":"https://a.invalid/play/1","poster":"https://b.invalid/1.jpg"},
        {"title":"Drama Dua","stream":"https://a.invalid/play/2","poster":"https://b.invalid/2.jpg"},
        {"title":"Drama Tiga","stream":"https://a.invalid/play/3","poster":"https://b.invalid/3.jpg"},
        {"title":"Drama Empat","stream":"https://a.invalid/play/4","poster":"https://b.invalid/4.jpg"},
        {"title":"Iklan","stream":"https://iklan.invalid/x","poster":"https://b.invalid/5.jpg"},
        {"title":"Skrip","stream":"javascript:alert(1)","poster":"https://b.invalid/6.jpg"}]"""

    @Before fun remoteMode() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
    private fun Activity.all() = views(window.decorView)
    private fun Activity.webs() = all().filterIsInstance<WebView>()
    private fun Activity.shows(text: String) = all().filterIsInstance<TextView>().any { it.isShown && it.text.toString() == text }

    /** Selisih daftar film dihitung di thread latar sungguhan, jadi memajukan jam tiruan saja tidak cukup. */
    private fun waitFor(done: () -> Boolean) = repeat(200) { if (!done()) { Thread.sleep(20); idle(20) } }

    /** Menjawab pembacaan halaman seperti WebView sungguhan sampai pembacaannya selesai. */
    private fun Activity.answer(json: String) {
        idle(1_100)
        repeat(12) {
            idle(2_100)
            val web = webs().singleOrNull() ?: return
            if (shadowOf(web).lastEvaluatedJavascript.startsWith("scrollBy")) return@repeat
            shadowOf(web).lastEvaluatedJavascriptCallback.onReceiveValue(json)
        }
    }

    @Test fun `film di halaman depan situs tampil di beranda dan dibuka di situsnya`() {
        SourceStore(context).save(site)
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        assertTrue(home.shows("Situs Uji  •  membaca daftar film…"))
        home.answer(page)
        idle(100)
        assertTrue(home.shows("Situs Uji"))
        assertEquals("WebView dibuang setelah selesai", 0, home.webs().size)
        assertEquals(listOf("Drama Satu", "Drama Dua", "Drama Tiga", "Drama Empat"), SiteFilmStore(context).films(site.url).map { it.title })
        waitFor { home.all().any { it.contentDescription == "Drama Satu, a.invalid" && it.isFocused } }
        val first = home.all().first { it.contentDescription == "Drama Satu, a.invalid" }
        assertTrue("fokus pindah ke film situs selama remote belum dipakai", first.isFocused)
        first.performClick()
        assertEquals("https://a.invalid/play/1", shadowOf(home).nextStartedActivity.getStringExtra(BrowserActivity.EXTRA_URL))
    }

    @Test fun `situs yang tidak terbaca memberi tombol buka dan tidak menghapus daftar lama`() {
        SourceStore(context).save(site)
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        home.answer("[]")
        idle(100)
        assertTrue(home.shows("Situs Uji  •  daftar film tidak terbaca"))
        assertTrue(home.shows("Buka situs"))
        assertEquals(0, home.webs().size)
    }

    @Test fun `daftar tersimpan langsung tampil tanpa membuka situs lagi`() {
        SourceStore(context).save(site)
        SiteFilmStore(context).save(site.url, SiteFilmLoader.parse(page, site.url))
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle(1_500)
        assertTrue(home.all().any { it.contentDescription == "Drama Dua, a.invalid" })
        assertEquals(0, home.webs().size)
        assertFalse(SiteFilmStore(context).isFresh(site.url, System.currentTimeMillis() + 4 * 60 * 60 * 1000L))
    }

    @Test fun `meninggalkan beranda menghentikan pembacaan situs`() {
        SourceStore(context).save(site)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle(1_100)
        assertEquals(1, controller.get().webs().size)
        controller.pause()
        idle(60_000)
        assertEquals(0, controller.get().webs().size)
    }

    @Test fun `bilah browser di layar sentuh tinggal tombol kecil`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val browser = Robolectric.buildActivity(
            BrowserActivity::class.java, Intent().putExtra(BrowserActivity.EXTRA_URL, "https://a.invalid/play/1")
        ).setup().get()
        idle()
        val address = browser.all().filterIsInstance<EditText>().first()
        fun menu() = browser.all().first { it.contentDescription == "Tampilkan alamat dan tombol Simpan" }
        val web = browser.webs().single()
        fun touchPage() = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 0).let(web::dispatchTouchEvent)
        touchPage()
        assertFalse(address.isShown)
        assertTrue(menu().isShown)
        menu().performClick()
        assertTrue(address.isShown)
        assertFalse(menu().isShown)
        touchPage()
        assertFalse(address.isShown)
    }

    @Test fun `halaman depan disimpan sebagai situs dan halaman film sebagai kartu`() {
        assertTrue(listOf("https://wetv.vip", "https://wetv.vip/id", "https://studio.blender.org/films/").all(::isFrontPage))
        assertFalse(listOf("https://wetv.vip/id/play/x1", "https://vimeo.com/76979871").any(::isFrontPage))
    }

    @Test fun `simpanan versi lama dipindahkan ke jenis yang benar`() {
        val store = SourceStore(context)
        store.save(Source("1", "WeTV", "https://wetv.vip/id", SourceType.WEB, "https://b.invalid/logo.jpg"))
        store.save(Source("2", "Drama", "https://wetv.vip/id/play/x1", SourceType.WEB, "https://b.invalid/1.jpg"))
        assertEquals(listOf(SourceType.WEB, SourceType.PAGE), store.all().map { it.type })
        assertNull(store.all()[0].imageUrl)
        assertEquals("judul halaman diganti nama situs", "wetv.vip", store.all()[0].name)
        assertEquals("https://b.invalid/1.jpg", store.all()[1].imageUrl)
    }

    @Test fun `sampul diambil dari HTML halaman filmnya`() {
        val html = """<head><meta property="og:title" content="A"/><META content='http://b.invalid/1.jpg?a=1&amp;b=2' property='og:image'></head>"""
        assertEquals("https://b.invalid/1.jpg?a=1&b=2", SavedPage.imageFromHtml(html))
        assertNull(SavedPage.imageFromHtml("<html></html>"))
        assertTrue(SavedPage.parse("""{"title":"A","image":"","stale":true}""", "https://a.invalid/play/1").stale)
    }

    @Test fun `film yang baru disimpan menjadi gambar utama di layar sentuh`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
        controller.pause()
        SourceStore(context).save(Source("2", "Drama Baru", "https://a.invalid/play/9", SourceType.PAGE, "https://b.invalid/9.jpg"))
        controller.resume()
        repeat(10) { Thread.sleep(30); idle() }
        val hero = controller.get().all().filterIsInstance<TextView>().first { it.textSize > 60 }
        assertEquals("Drama Baru", hero.text.toString())
    }

    @Test fun `logo situs tidak dipakai sebagai sampul film`() {
        val logo = "https://b.invalid/logo.jpg"
        assertEquals("https://b.invalid/1.jpg", SavedPage.pickImage("https://b.invalid/1.jpg", logo, "https://b.invalid/k.jpg", null))
        assertEquals("https://b.invalid/k.jpg", SavedPage.pickImage("$logo?x=1", logo, "https://b.invalid/k.jpg", null))
        assertEquals("https://b.invalid/s.jpg", SavedPage.pickImage(logo, logo, null, "https://b.invalid/s.jpg"))
        assertNull(SavedPage.pickImage(null, null, null, null))
        assertEquals("https://wetv.vip/id", SavedPage.frontPageOf("https://wetv.vip/id/play/x/y"))
        assertEquals("https://vimeo.com/", SavedPage.frontPageOf("https://vimeo.com/123"))
        SiteFilmStore(context).save(site.url, SiteFilmLoader.parse(page, site.url))
        assertEquals("https://b.invalid/2.jpg", SiteFilmStore(context).posterOf("https://a.invalid/play/2/ep1"))
        assertNull(SiteFilmStore(context).posterOf("https://a.invalid/play/22"))
    }

    @Test fun `film situs yang datang belakangan tidak merebut fokus remote`() {
        SourceStore(context).save(site)
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        home.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        val before = home.window.currentFocus
        home.answer(page)
        idle(100)
        assertTrue(before === home.window.currentFocus)
    }

    @Test fun `gambar utama di layar sentuh mengikuti baris teratas`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        SourceStore(context).save(site)
        SiteFilmStore(context).save(site.url, SiteFilmLoader.parse(page, site.url))
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle(100)
        assertEquals("Drama Satu", home.all().filterIsInstance<TextView>().first { it.textSize > 60 }.text.toString())
    }

    @Test fun `poster tegak dikelompokkan di baris sendiri`() {
        SourceStore(context).save(site)
        fun film(id: Int, tall: Boolean) = Movie("Film $id", "", "", "https://a.invalid/play/$id", "https://b.invalid/$id.jpg", tall)
        SiteFilmStore(context).save(site.url, listOf(film(1, false), film(2, true), film(3, true)))
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val home = controller.get()
        idle(100)
        assertTrue(home.shows("Situs Uji"))
        assertTrue(home.shows("Situs Uji  •  Lainnya"))
        val wide = home.all().first { it.contentDescription == "Film 1" }
        val tall = home.all().first { it.contentDescription == "Film 2" }
        assertFalse(wide.parent === tall.parent)
        assertTrue(wide.width > (wide as ViewGroup).getChildAt(0).height)
        assertTrue(tall.width < (tall as ViewGroup).getChildAt(0).height)
        controller.pause()

        // Situs yang semua gambarnya tegak cukup satu baris tanpa pesan kosong.
        SiteFilmStore(context).save(site.url, listOf(film(2, true), film(3, true)))
        val again = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle(100)
        assertTrue(again.shows("Situs Uji"))
        assertFalse(again.shows("Situs Uji  •  Lainnya"))
        assertEquals("Film 2", again.window.currentFocus?.contentDescription)
    }

    @Test fun `daftar versi lama dibaca ulang agar posternya dikelompokkan`() {
        val store = SiteFilmStore(context)
        store.save(site.url, SiteFilmLoader.parse(page, site.url))
        assertTrue(store.isFresh(site.url))
        val prefs = context.getSharedPreferences("movie24_site_films", Context.MODE_PRIVATE)
        prefs.edit().putString(site.url, prefs.getString(site.url, "")!!.replace("\"version\":2,", "")).commit()
        assertFalse(store.isFresh(site.url))
        assertEquals(4, store.films(site.url).size)
    }

    @Test fun `layar awal browser menawarkan situs tersimpan`() {
        val store = SourceStore(context)
        store.save(Source("2", "Film Simpanan", "https://a.invalid/play/9", SourceType.PAGE))
        store.save(site)
        store.save(Source("3", "Katalog Uji", "https://a.invalid/k.json", SourceType.CATALOG))
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val browser = controller.get()
        idle()
        assertTrue(listOf("Situs Uji", "Film Simpanan").all { browser.shows(it) })
        assertFalse(browser.shows("Kelola sumber"))
        assertFalse(browser.shows("Katalog Uji"))
        val address = browser.all().filterIsInstance<EditText>().first()
        val below = address.focusSearch(View.FOCUS_DOWN)
        assertTrue("Bawah dari kolom alamat: $below", (below as TextView).text.toString() in listOf("Situs Uji", "Film Simpanan"))

        store.save(Source("4", "Situs Baru", "https://c.invalid/", SourceType.WEB))
        controller.pause().resume()
        assertTrue(browser.shows("Situs Baru"))

        browser.all().filterIsInstance<TextView>().first { it.text.toString() == "Situs Uji" }.performClick()
        assertEquals(site.url, shadowOf(browser.webs().single()).lastLoadedUrl)
        assertTrue(browser.webs().single().isShown)
        assertFalse(browser.shows("Situs Uji"))
    }
}
