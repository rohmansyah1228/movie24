package id.tubapustaka.tubamovietv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Looper
import android.view.View
import android.view.ViewGroup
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun prepare() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        // Di perangkat, izin milik aplikasi sendiri ini diberikan otomatis saat dipasang.
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
    private fun Activity.texts() = views(window.decorView).filterIsInstance<TextView>()
    private fun Activity.button(text: String) = texts().first { it.text.toString() == text }
    private fun settings() = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()

    @Test fun `tombol pengaturan ada di pojok kanan atas dan terjangkau remote`() {
        val home = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        val button = home.button("Pengaturan")
        val place = IntArray(2).also(button::getLocationInWindow)
        assertTrue("x=${place[0]}", place[0] + button.width > home.window.decorView.width * 9 / 10)
        assertTrue("y=${place[1]}", place[1] < home.window.decorView.height / 5)
        assertEquals(button, home.button("Kelola sumber").focusSearch(View.FOCUS_RIGHT))
        button.performClick()
        assertEquals(SettingsActivity::class.java.name, shadowOf(home).nextStartedActivity.component?.className)
    }

    @Test fun `semua menu pengaturan terjangkau remote`() {
        val screen = settings()
        assertEquals(screen.button("Kelola sumber"), screen.window.currentFocus)
        assertEquals(screen.button("Perbarui daftar film"), screen.button("Kelola sumber").focusSearch(View.FOCUS_DOWN))
        assertTrue(screen.button("Kelola sumber").focusSearch(View.FOCUS_RIGHT) is EditText)
        val input = screen.texts().filterIsInstance<EditText>().single()
        assertEquals(screen.button("Periksa pembaruan"), input.focusSearch(View.FOCUS_DOWN))
    }

    @Test fun `perbarui daftar film membuat situs dibaca ulang tanpa menghapus daftarnya`() {
        val url = "https://a.invalid/"
        val store = SiteFilmStore(context)
        store.save(url, listOf(Movie("Film", "", "", "https://a.invalid/1", "https://a.invalid/1.jpg")))
        assertTrue(store.isFresh(url))
        settings().button("Perbarui daftar film").performClick()
        assertFalse(store.isFresh(url))
        assertEquals(1, store.films(url).size)
    }

    @Test fun `nama repositori dikenali dari berbagai bentuk`() {
        listOf("budi/movie24", " budi/movie24 ", "github.com/budi/movie24", "https://github.com/budi/movie24/releases", "https://github.com/budi/movie24.git")
            .forEach { assertEquals(it, "budi/movie24", Updates.repoOrNull(it)) }
        listOf("", "movie24", "https://a.invalid/budi/movie24", "budi/../x y").forEach { assertNull(it, Updates.repoOrNull(it)) }
    }

    @Test fun `versi dibandingkan sebagai angka`() {
        assertTrue(Updates.isNewer("0.10.0", "0.9.9"))
        assertTrue(Updates.isNewer("1", "0.10.0"))
        assertFalse(Updates.isNewer("0.10.0", "0.10.0"))
        assertFalse(Updates.isNewer("0.10", "0.10.0"))
        assertFalse(Updates.isNewer("0.9.0", "0.10.0"))
        assertFalse(Updates.isNewer("terbaru", "0.10.0"))
    }

    @Test fun `rilis dibaca dan yang tanpa APK HTTPS diabaikan`() {
        fun release(vararg urls: String) =
            """{"tag_name":"v0.11.0","assets":[${urls.joinToString { "{\"name\":\"x\",\"browser_download_url\":\"$it\"}" }}]}"""
        val apk = "https://github.com/budi/movie24/releases/download/v0.11.0/Movie24.apk"
        assertEquals(Update("0.11.0", apk), Updates.parse(release("https://github.com/x.zip", apk)))
        assertNull(Updates.parse(release("https://github.com/x.zip")))
        assertNull(Updates.parse(release("http://github.com/x.apk")))
        assertNull(Updates.parse("""{"tag_name":"v1"}"""))
    }

    @Test fun `alamat kosong ditolak dan kegagalan jaringan dilaporkan`() {
        val screen = settings()
        val input = screen.texts().filterIsInstance<EditText>().single()
        assertEquals("rohmansyah1228/movie24", input.text.toString())
        input.setText("")
        screen.button("Periksa pembaruan").performClick()
        assertEquals("Tulis seperti nama/repositori", input.error.toString())
        input.setText("github.com/a-tidak-ada/x")
        screen.button("Periksa pembaruan").performClick()
        assertEquals("a-tidak-ada/x", Updates(context).repo)
        repeat(100) { if (screen.texts().none { it.text.startsWith("Gagal") }) { Thread.sleep(50); idle() } }
        assertTrue(screen.texts().any { it.text.startsWith("Gagal: ") })
    }

    @Test fun `permintaan persetujuan Android dibuka dan pembatalan dilaporkan`() {
        val screen = settings()
        fun send(status: Int, confirm: Intent? = null) {
            context.sendBroadcast(Intent(Updates.ACTION_STATUS).setPackage(context.packageName)
                .putExtra(PackageInstaller.EXTRA_STATUS, status).putExtra(Intent.EXTRA_INTENT, confirm))
            idle()
        }
        send(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("uji.PASANG"))
        assertEquals("uji.PASANG", shadowOf(screen).nextStartedActivity.action)
        send(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertTrue(screen.texts().any { it.text.toString() == "Pemasangan dibatalkan." })
    }

    @Test fun `berkas yang bukan aplikasi ini tidak pernah dipasang`() {
        val result = runCatching { Updates(context).download(Update("9", "https://a.invalid/x.apk")) {} }
        assertTrue(result.isFailure)
        assertTrue(context.packageManager.packageInstaller.mySessions.isEmpty())
    }
}
