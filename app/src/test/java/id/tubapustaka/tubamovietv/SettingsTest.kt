package id.tubapustaka.tubamovietv

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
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
        assertTrue(screen.button("Kelola sumber").focusSearch(View.FOCUS_RIGHT) == screen.button("Periksa pembaruan"))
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

    private val info = "versionCode=99\nversionName=9.0\nfile=Movie24-9.0.apk\nsha256=%s\nnotes=Uji = coba.\n"

    @Test fun `keterangan versi dibaca dan yang janggal ditolak`() {
        val hash = "a".repeat(64)
        assertEquals(Update(99, "9.0", "Movie24-9.0.apk", hash, "Uji = coba."), Updates.parse(info.format(hash)))
        listOf(
            "", "404: Not Found", info.format("pendek"), info.format(hash).replace("99", "x"),
            info.format(hash).replace("Movie24-9.0.apk", "../jahat.apk"), info.format(hash).replace(".apk", ".exe")
        ).forEach { assertTrue(it, runCatching { Updates.parse(it) }.isFailure) }
    }

    @Test fun `kegagalan memeriksa dilaporkan`() {
        assertTrue(runCatching { Updates(context, "https://a.invalid/").check() }.isFailure)
    }

    @Test fun `pembaruan diunduh oleh Android dan dicocokkan sebelum ditawarkan`() {
        val permissions = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions
        assertFalse(permissions.orEmpty().any { "INSTALL" in it })

        val screen = settings()
        val apk = "isi apk".toByteArray()
        val update = Updates.parse(info.format(Updates.sha256(apk.inputStream())))
        SettingsActivity::class.java.getDeclaredMethod("showUpdate", Update::class.java).apply { isAccessible = true }.invoke(screen, update)
        val manager = context.getSystemService(DownloadManager::class.java)

        fun download(content: ByteArray) {
            screen.button("Unduh 9.0").performClick()
            val id = Updates(context).find(update)!!.id
            val request = shadowOf(shadowOf(manager).getRequest(id))
            assertEquals("Movie24-9.0.apk", request.destination.lastPathSegment)
            request.setStatus(DownloadManager.STATUS_SUCCESSFUL)
            manager.getUriForDownloadedFile(id)?.let { shadowOf(context.contentResolver).registerInputStream(it, content.inputStream()) }
            context.sendBroadcast(Intent(DownloadManager.ACTION_DOWNLOAD_COMPLETE).putExtra(DownloadManager.EXTRA_DOWNLOAD_ID, id))
            repeat(20) { Thread.sleep(20); idle() }
        }
        download("diganti orang".toByteArray())
        assertTrue(screen.texts().any { it.text.startsWith("Unduhan gagal") })
        download(apk)
        screen.button("Buka folder unduhan").performClick()
        assertEquals(DownloadManager.ACTION_VIEW_DOWNLOADS, shadowOf(screen).nextStartedActivity.action)
    }

    private fun tersedia(screen: SettingsActivity, update: Update) =
        SettingsActivity::class.java.getDeclaredMethod("showUpdate", Update::class.java).apply { isAccessible = true }.invoke(screen, update)

    private fun tunggu() = repeat(20) { Thread.sleep(20); idle() }

    @Test fun `unduhan yang dibatalkan dari notifikasi bisa diulang`() {
        val screen = settings()
        val manager = context.getSystemService(DownloadManager::class.java)
        val update = Updates.parse(info.format("a".repeat(64)))
        tersedia(screen, update)
        screen.button("Unduh 9.0").performClick()
        // Android tidak mengirim kabar apa pun saat unduhan dibatalkan.
        manager.remove(Updates(context).find(update)!!.id)
        screen.button("Unduh 9.0").performClick()
        tunggu()
        assertNull("folder Download dibuka, bukan mengunduh lagi", shadowOf(screen).nextStartedActivity)
        assertEquals(1, shadowOf(manager).requestCount)
    }

    @Test fun `keluar dari Pengaturan tidak membuat unduhan dobel`() {
        val apk = "isi apk".toByteArray()
        val update = Updates.parse(info.format(Updates.sha256(apk.inputStream())))
        val manager = context.getSystemService(DownloadManager::class.java)
        val first = settings()
        tersedia(first, update)
        first.button("Unduh 9.0").performClick()
        first.finish()

        val running = settings()
        tersedia(running, update)
        running.button("Unduh 9.0").performClick()
        assertEquals("selagi berjalan", 1, shadowOf(manager).requestCount)

        val id = Updates(context).find(update)!!.id
        shadowOf(shadowOf(manager).getRequest(id)).setStatus(DownloadManager.STATUS_SUCCESSFUL)
        manager.getUriForDownloadedFile(id)?.let { shadowOf(context.contentResolver).registerInputStream(it, apk.inputStream()) }
        val done = settings()
        tersedia(done, update)
        tunggu()
        done.button("Buka folder unduhan")
        assertEquals("setelah selesai", 1, shadowOf(manager).requestCount)
    }
}
