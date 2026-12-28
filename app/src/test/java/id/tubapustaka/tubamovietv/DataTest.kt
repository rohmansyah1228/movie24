package id.tubapustaka.tubamovietv

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class DataTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun movie(id: Int) = Movie("Film $id", "", "", "https://a.invalid/$id.mp4")

    @Test fun `alamat ketikan hanya menerima https`() {
        assertEquals("https://a.invalid/x", typedUrlOrNull(" a.invalid/x "))
        assertEquals("HTTPS://a.invalid", typedUrlOrNull("HTTPS://a.invalid"))
        listOf("", "http://a.invalid", "intent://a.invalid", "https://", "dua kata").forEach {
            assertNull(it, typedUrlOrNull(it))
        }
    }

    @Test fun `katalog melewati item tidak valid dan duplikat`() {
        val movies = Catalog.parse(
            """{"movies":[
                {"title":"A","stream":"https://a.invalid/1.mp4","poster":"https://a.invalid/1.jpg"},
                {"title":"Duplikat","stream":"https://a.invalid/1.mp4"},
                {"title":"HTTP","stream":"http://a.invalid/2.mp4"},
                {"title":"","stream":"https://a.invalid/3.mp4"},
                "bukan objek",
                {"title":"B","stream":"https://a.invalid/4.m3u8","poster":"http://a.invalid/4.jpg"}]}"""
        )
        assertEquals(listOf("A", "B"), movies.map { it.title })
        assertEquals("https://a.invalid/1.jpg", movies[0].posterUrl)
        assertNull(movies[1].posterUrl)
        assertEquals(1, Catalog.parse("""[{"title":"A","stream":"https://a.invalid/1.mp4"}]""").size)
        assertThrows(IOException::class.java) { Catalog.parse("<html></html>") }
    }

    @Test fun `sumber tahap 3 dipindahkan lalu bisa diubah dan dihapus`() {
        context.getSharedPreferences("tuba_movie_tv", 0).edit()
            .putString("source_name", "Lama").putString("source_url", "https://lama.invalid").commit()
        val store = SourceStore(context)
        val old = store.all().single()
        assertEquals("Lama" to SourceType.WEB, old.name to old.type)
        store.save(Source("2", "Baru", "https://baru.invalid/k.json", SourceType.CATALOG))
        store.save(old.copy(name = "Diubah"))
        assertEquals(listOf("Diubah", "Baru"), SourceStore(context).all().map { it.name })
        store.delete(old.id)
        store.delete("2")
        assertEquals(emptyList<Source>(), SourceStore(context).all())
    }

    @Test fun `riwayat menyimpan posisi dan menghapus yang selesai`() {
        val store = HistoryStore(context)
        store.record(movie(1), 1_000, 100_000)
        store.record(movie(1), 30_000, -1)
        assertEquals(0, store.all().size)
        store.record(movie(1), 30_000, 100_000)
        store.record(movie(2), 40_000, 100_000)
        assertEquals(listOf("Film 2", "Film 1"), store.all().map { it.movie.title })
        assertEquals(30_000, store.positionOf(movie(1).streamUrl))
        store.record(movie(1), 96_000, 100_000)
        assertEquals(listOf("Film 2"), store.all().map { it.movie.title })
        (3..30).forEach { store.record(movie(it), 40_000, 100_000) }
        assertEquals(20, store.all().size)
    }
}
