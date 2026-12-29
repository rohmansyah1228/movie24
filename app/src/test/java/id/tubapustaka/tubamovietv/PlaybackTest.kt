package id.tubapustaka.tubamovietv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

/** Pemutar bawaan dengan suara sungguhan dari server HTTPS lokal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlaybackTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val requests = AtomicInteger()

    /** Menahan sambungan sampai tes selesai, supaya film tidak habis lebih dulu oleh jam tiruan. */
    private val finished = CountDownLatch(1)
    private lateinit var server: SSLServerSocket
    private val pages = ConcurrentHashMap<String, (Reply, Int) -> Unit>()
    private val controllers = mutableListOf<ActivityController<PlayerActivity>>()

    @Before fun start() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        HttpsURLConnection.setDefaultSSLSocketFactory(ssl.socketFactory)
        server = ssl.serverSocketFactory.createServerSocket(0, 50, InetAddress.getByName("localhost")) as SSLServerSocket
        thread(isDaemon = true) {
            runCatching { while (true) server.accept().let { socket -> thread(isDaemon = true) { runCatching { socket.use(::answer) } } } }
        }
    }

    private fun answer(socket: Socket) {
        val lines = generateSequence(socket.getInputStream().bufferedReader()::readLine).takeWhile { it.isNotEmpty() }.toList()
        val range = lines.firstOrNull { it.startsWith("Range:", ignoreCase = true) }
        val from = range?.substringAfter("bytes=")?.substringBefore("-")?.toInt() ?: 0
        pages[lines.first().split(" ")[1]]?.invoke(Reply(socket.getOutputStream(), from), requests.incrementAndGet())
    }

    private class Reply(private val out: OutputStream, private val from: Int) {
        fun fail(status: Int) = head("$status Galat", 0)

        private fun head(status: String, length: Int, extra: String = "") =
            out.write("HTTP/1.1 $status\r\nContent-Length: $length\r\nConnection: close\r\n$extra\r\n".toByteArray())

        /** Mengirim sebagian lalu memutus sambungan, seperti internet yang mati di tengah film. */
        fun cut(body: ByteArray, limit: Int, whenCut: CountDownLatch) {
            // Bentuk chunked, karena Java (bukan Android) diam saja bila Content-Length tidak terpenuhi.
            out.write("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nAccept-Ranges: bytes\r\n\r\n".toByteArray())
            for (start in 0 until limit step 8_000) {
                out.write("1f40\r\n".toByteArray())
                out.write(body, start, 8_000)
                out.write("\r\n".toByteArray())
            }
            out.flush()
            whenCut.await()
        }

        fun send(body: ByteArray, type: String = "audio/wav") {
            val length = body.size - from
            if (from > 0) head("206 Sebagian", length, "Content-Type: $type\r\nContent-Range: bytes $from-${body.size - 1}/${body.size}\r\n")
            else head("200 OK", length, "Content-Type: $type\r\nAccept-Ranges: bytes\r\n")
            out.write(body, from, length)
            out.flush()
        }
    }

    @After fun stop() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        finished.countDown()
        server.close()
        HttpsURLConnection.setDefaultSSLSocketFactory(originalSsl)
    }

    private fun serve(path: String, reply: (Reply, Int) -> Unit) { pages[path] = reply }

    private fun open(path: String): ActivityController<PlayerActivity> {
        val movie = Movie("Uji", "", "", url(path))
        return Robolectric.buildActivity(
            PlayerActivity::class.java,
            Intent(context, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_MOVIE, movie.toJson().toString())
        ).setup().also { controllers += it }
    }

    private fun url(path: String) = "https://localhost:${server.localPort}$path"
    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
    private fun Activity.all() = views(window.decorView)
    private val ActivityController<PlayerActivity>.player: Player get() = get().all().filterIsInstance<PlayerView>().single().player!!
    private fun ActivityController<PlayerActivity>.shows(text: String) =
        get().all().filterIsInstance<TextView>().any { it.isShown && it.text.toString() == text }

    /** Jam tiruan dimajukan sambil memberi waktu nyata untuk thread pemutar dan jaringan. */
    private fun pass(rounds: Int) = repeat(rounds) {
        Thread.sleep(4)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
    }

    /** Dibatasi waktu nyata, karena komputer yang sibuk butuh waktu lebih lama. */
    private fun waitFor(done: () -> Boolean): Boolean {
        val limit = System.nanoTime() + 20_000_000_000
        while (!done()) {
            if (System.nanoTime() > limit) return false
            pass(1)
        }
        return true
    }

    private fun ActivityController<PlayerActivity>.waitPlaying() = apply {
        assertTrue("tidak mulai: ${player.playerError}", waitFor { player.currentPosition > 500 })
    }

    @Test fun `film yang dijeda tetap dijeda sepulang dari Home`() {
        serve("/a.wav") { http, _ -> http.cut(sound(600), 40 * RATE, whenCut = finished) }
        val screen = open("/a.wav").waitPlaying()
        screen.player.pause()
        screen.pause().stop()
        screen.restart().start().resume()
        assertFalse(screen.player.playWhenReady)
    }

    @Test fun `pilihan bahasa dan kecepatan bertahan sepulang dari Home`() {
        serve("/a.wav") { http, _ -> http.cut(sound(600), 40 * RATE, whenCut = finished) }
        val screen = open("/a.wav").waitPlaying()
        screen.player.trackSelectionParameters = screen.player.trackSelectionParameters.buildUpon()
            .setPreferredTextLanguage("id").setPreferredAudioLanguage("ko").build()
        screen.player.setPlaybackSpeed(1.5f)
        val chosen = screen.player.trackSelectionParameters
        screen.pause().stop()
        screen.restart().start().resume()
        assertEquals(chosen, screen.player.trackSelectionParameters)
        assertEquals(1.5f, screen.player.playbackParameters.speed)
    }

    @Test fun `posisi film tercatat walau aplikasi mati mendadak`() {
        serve("/a.wav") { http, _ -> http.cut(sound(600), 40 * RATE, whenCut = finished) }
        val screen = open("/a.wav").waitPlaying()
        assertTrue("posisi ${screen.player.currentPosition}", waitFor { screen.player.currentPosition > 32_000 })
        pass(170)
        assertTrue("tercatat ${HistoryStore(context).positionOf(url("/a.wav"))}", HistoryStore(context).positionOf(url("/a.wav")) > 15_000)
    }

    @Test fun `internet yang putus sebentar tidak menghentikan film`() {
        val offline = CountDownLatch(1)
        serve("/a.wav") { http, n ->
            when {
                n == 1 -> http.cut(sound(600), limit = 20 * RATE, whenCut = offline)
                n <= 7 -> http.fail(503)
                else -> http.send(sound(600))
            }
        }
        val screen = open("/a.wav").waitPlaying()
        offline.countDown()
        waitFor { screen.player.currentPosition > 40_000 || screen.shows("Coba lagi") }
        assertFalse("berhenti di ${screen.player.currentPosition} setelah $requests permintaan", screen.shows("Coba lagi"))
        assertTrue("berhenti di ${screen.player.currentPosition}", screen.player.currentPosition > 40_000)
    }

    @Test fun `internet yang mati lama akhirnya memberi tombol coba lagi dan melanjutkan dari situ`() {
        val offline = CountDownLatch(1)
        var online = false
        serve("/a.wav") { http, n -> if (n == 1) http.cut(sound(600), 20 * RATE, offline) else if (online) http.send(sound(600)) else http.fail(503) }
        val screen = open("/a.wav").waitPlaying()
        offline.countDown()
        assertTrue(waitFor { screen.shows("Coba lagi") })
        val stopped = screen.player.currentPosition
        assertTrue("berhenti di $stopped", stopped in 15_000..25_000)
        online = true
        screen.get().all().first { it is TextView && it.text.toString() == "Coba lagi" }.performClick()
        assertTrue("posisi ${screen.player.currentPosition}", waitFor { screen.player.currentPosition > stopped + 5_000 })
        assertFalse(screen.shows("Coba lagi"))
    }

    @Test fun `alamat yang memang mati segera memberi tombol coba lagi`() {
        serve("/a.wav") { http, _ -> http.fail(404) }
        val screen = open("/a.wav")
        assertTrue(waitFor { screen.shows("Coba lagi") })
    }

    @Test fun `fokus tidak lari ke tombol pemutar di balik layar galat`() {
        serve("/a.wav") { http, _ -> http.fail(404) }
        val screen = open("/a.wav")
        assertTrue(waitFor { screen.shows("Coba lagi") })
        pass(20)
        val button = screen.get().window.currentFocus!!
        assertEquals("Coba lagi", (button as TextView).text.toString())
        listOf(View.FOCUS_UP, View.FOCUS_DOWN, View.FOCUS_LEFT, View.FOCUS_RIGHT).forEach {
            assertSame("arah $it", button, button.focusSearch(it) ?: button)
        }
    }

    @Test fun `siaran HLS tanpa akhiran m3u8 dikenali`() {
        val list = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-VERSION:3\n#EXTINF:6,\n/x.ts\n#EXTINF:6,\n/y.ts\n"
        serve("/siaran") { http, _ -> http.send(list.toByteArray(), type = "application/vnd.apple.mpegurl") }
        val screen = open("/siaran")
        waitFor { screen.player.currentManifest is HlsManifest || screen.shows("Coba lagi") }
        assertTrue("galat: ${screen.player.playerError?.cause}", screen.player.currentManifest is HlsManifest)
    }

    @Test fun `simpanan video menyisakan memori untuk aplikasi`() {
        val mb = 1024 * 1024
        assertEquals("TV kecil", 32 * mb, PlayerActivity.bufferBytes(128L * mb))
        assertEquals(48 * mb, PlayerActivity.bufferBytes(192L * mb))
        assertEquals("tidak melebihi bawaan", 128 * mb, PlayerActivity.bufferBytes(2_048L * mb))
    }

    @Test fun `film dijeda saat headset dicabut`() {
        serve("/a.wav") { http, _ -> http.cut(sound(600), 40 * RATE, whenCut = finished) }
        val screen = open("/a.wav").waitPlaying()
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        waitFor { !screen.player.playWhenReady }
        assertFalse(screen.player.playWhenReady)
    }

    companion object {
        private const val RATE = 8_000
        private lateinit var ssl: SSLContext
        private lateinit var originalSsl: SSLSocketFactory

        /** Kunci sekali pakai untuk localhost, dibuat setiap kali tes dijalankan. */
        @BeforeClass @JvmStatic fun makeKey() {
            originalSsl = HttpsURLConnection.getDefaultSSLSocketFactory()
            val password = "ujicoba"
            val file = File.createTempFile("uji", ".p12").apply { delete(); deleteOnExit() }
            ProcessBuilder(
                System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-alias", "a", "-keyalg", "RSA", "-dname", "CN=localhost",
                "-ext", "SAN=dns:localhost", "-storetype", "PKCS12", "-storepass", password, "-keystore", file.path
            ).inheritIO().start().waitFor()
            val keys = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password.toCharArray()) } }
            val trusted = KeyStore.getInstance("PKCS12").apply { load(null, null); setCertificateEntry("a", keys.getCertificate("a")) }
            ssl = SSLContext.getInstance("TLS").apply {
                init(
                    KeyManagerFactory.getInstance("PKIX").apply { init(keys, password.toCharArray()) }.keyManagers,
                    TrustManagerFactory.getInstance("PKIX").apply { init(trusted) }.trustManagers, null
                )
            }
        }

        @AfterClass @JvmStatic fun restore() = HttpsURLConnection.setDefaultSSLSocketFactory(originalSsl)

        /** WAV senyap 8 bit mono, yang bisa diputar tanpa dekoder. */
        private fun sound(seconds: Int): ByteArray {
            val size = seconds * RATE
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16)
                .putShort(1).putShort(1).putInt(RATE).putInt(RATE).putShort(1).putShort(8)
                .put("data".toByteArray()).putInt(size).array()
            return ByteArrayOutputStream(44 + size).apply { write(header); write(ByteArray(size) { 128.toByte() }) }.toByteArray()
        }
    }
}
