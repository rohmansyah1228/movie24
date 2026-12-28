package id.tubapustaka.tubamovietv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import java.io.File

/** Layar 960x540 dp, ukuran umum Android TV. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val movie = Movie("Film Uji", "Drama", "", "https://a.invalid/uji.mp4")

    @Before fun remoteMode() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()

    private fun Activity.button(text: String) =
        views(window.decorView).filterIsInstance<TextView>().first { it.text.toString() == text }

    /** Meniru tombol arah remote. */
    private fun Activity.press(direction: Int) {
        window.currentFocus?.focusSearch(direction)?.requestFocus(direction)
        idle()
    }

    private fun Activity.shot(name: String) {
        val view = window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `beranda fokus ke kartu dan tombol pengaturan terjangkau`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
        val home = controller.get()
        home.shot("beranda")
        assertEquals("Sintel, Animasi fantasi • 15 menit", home.window.currentFocus?.contentDescription)
        assertTrue(views(home.window.decorView).filterIsInstance<TextView>().any { it.isShown && it.textSize > 60 && it.text == "Sintel" })

        home.press(View.FOCUS_RIGHT)
        assertEquals("Tears of Steel, Fiksi ilmiah • 12 menit", home.window.currentFocus?.contentDescription)
        assertTrue(views(home.window.decorView).filterIsInstance<TextView>().any { it.isShown && it.textSize > 60 && it.text == "Tears of Steel" })
        home.press(View.FOCUS_DOWN)
        assertEquals("Tambah situs", (home.window.currentFocus as? TextView)?.text?.toString())
        val settings = home.button("Kelola sumber")
        repeat(2) { home.press(View.FOCUS_UP) }
        repeat(2) { if (home.window.currentFocus !== settings) home.press(View.FOCUS_RIGHT) }
        assertSame(settings, home.window.currentFocus)
        val visible = Rect()
        assertTrue(settings.getGlobalVisibleRect(visible))
        assertEquals(settings.height, visible.height())
        settings.performClick()
        assertEquals(
            SourceSettingsActivity::class.java.name,
            shadowOf(home).nextStartedActivity.component?.className
        )
    }

    @Test fun `riwayat tampil lebih dulu dan bisa dihapus dengan tahan OK`() {
        HistoryStore(context).record(movie, 40_000, 100_000)
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        home.shot("beranda_riwayat")
        val card = home.window.currentFocus!!
        assertEquals("Film Uji, Drama", card.contentDescription)
        card.performLongClick()
        idle()
        assertEquals(0, HistoryStore(context).all().size)
        assertNotNull(home.window.currentFocus)
        assertEquals("Sintel, Animasi fantasi • 15 menit", home.window.currentFocus?.contentDescription)
    }

    @Test fun `sumber bisa ditambah dan alamat http ditolak`() {
        val settings = Robolectric.buildActivity(SourceSettingsActivity::class.java).setup().get()
        idle()
        val (name, url) = views(settings.window.decorView).filterIsInstance<android.widget.EditText>()
        name.setText("Koleksi")
        url.setText("http://a.invalid/k.json")
        settings.button("Tambah sumber").performClick()
        assertEquals(0, SourceStore(context).all().size)
        url.setText("a.invalid/k.json")
        settings.button("Jenis: Situs web").performClick()
        settings.button("Tambah sumber").performClick()
        idle()
        settings.shot("pengaturan")
        val saved = SourceStore(context).all().single()
        assertEquals("https://a.invalid/k.json" to SourceType.CATALOG, saved.url to saved.type)

        settings.button("Ubah").performClick()
        settings.button("Jenis: Katalog film").performClick()
        settings.button("Simpan perubahan").performClick()
        assertEquals(saved.copy(type = SourceType.WEB), SourceStore(context).all().single())
    }

    @Test fun `pemutar dibuat ulang setelah kembali dari Home`() {
        val intent = Intent(context, PlayerActivity::class.java)
            .putExtra(PlayerActivity.EXTRA_MOVIE, movie.toJson().toString())
        val controller = Robolectric.buildActivity(PlayerActivity::class.java, intent).setup()
        val view = views(controller.get().window.decorView)
            .filterIsInstance<androidx.media3.ui.PlayerView>().single()
        assertNotNull(view.player)
        controller.pause().stop()
        assertNull(view.player)
        controller.restart().start().resume()
        assertNotNull(view.player)
        controller.pause().stop().destroy()
    }

    @Test fun `pemutar menutup bila film tidak valid`() {
        val player = Robolectric.buildActivity(PlayerActivity::class.java).create().get()
        assertTrue(player.isFinishing)
        assertFalse(player.isDestroyed)
    }

    @Test fun `browser menampilkan video layar penuh dan Back menutupnya`() {
        val browser = Robolectric.buildActivity(BrowserActivity::class.java).setup().get()
        val web = views(browser.window.decorView).filterIsInstance<WebView>().single()
        val video = View(browser).apply { isFocusable = true }
        var hidden = 0
        web.webChromeClient!!.onShowCustomView(video) { hidden++ }
        assertTrue(video.isAttachedToWindow)
        assertTrue(video.isFocused)
        browser.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        browser.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        assertFalse(video.isAttachedToWindow)
        assertEquals(1, hidden)
        assertFalse(browser.isFinishing)
        assertFalse(web.webChromeClient!!.onCreateWindow(web, false, true, null))
    }
}
