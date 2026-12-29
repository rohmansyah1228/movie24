package id.tubapustaka.tubamovietv

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class UjiTest {
    @Test
    fun halamanUjiDilayaniDariApk() {
        RuntimeEnvironment.getApplication()
        val answer = testPages!!
        for (page in listOf(TestPages.START, "https://pemutar.movie24.test/pemutar.html?k=dasar", "https://pemutar.movie24.test/film.webm")) {
            val response = answer(Uri.parse(page))!!
            assertEquals(page, 200, response.statusCode)
            assertTrue(page, response.data.read() >= 0)
        }
        assertEquals(404, answer(Uri.parse("https://uji.movie24.test/favicon.ico"))!!.statusCode)
        assertNull("situs lain tidak disentuh", answer(Uri.parse("https://example.com/uji.html")))
    }

    @Test
    fun layarAwalTerbuka() {
        Robolectric.buildActivity(UjiActivity::class.java).setup()
    }
}
