package id.tubapustaka.tubamovietv

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
class PlayerActivity : Activity() {
    companion object {
        const val EXTRA_MOVIE = "movie"
        private const val SAVE_EVERY_MS = 15_000L

        /** Jeda sebelum mencoba menyambung lagi sendiri; setelah semuanya gagal barulah pengguna diminta. */
        private val RECONNECT_MS = longArrayOf(0, 2_000, 5_000, 10_000, 15_000)

        /** Bawaan ExoPlayer sampai 144 MB, sedangkan jatah satu aplikasi di TV sering hanya 128-256 MB. */
        fun bufferBytes(maxMemory: Long) = (maxMemory / 4).coerceAtMost(128L * 1024 * 1024).toInt()
    }

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var errorView: View
    private lateinit var retryButton: View
    private lateinit var movie: Movie
    private val history by lazy { HistoryStore(this) }
    private var resumeAt = 0L
    private var paused = false
    private var tracks: TrackSelectionParameters? = null
    private var speed = PlaybackParameters.DEFAULT
    private var streamType: String? = null
    private var hasPlayed = false
    private var reconnects = 0
    private val reconnect = Runnable { player?.prepare() }
    private val savePosition = object : Runnable {
        override fun run() {
            recordPosition()
            playerView.postDelayed(this, SAVE_EVERY_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        movie = Movie.fromJsonString(intent.getStringExtra(EXTRA_MOVIE)) ?: run {
            finish()
            return
        }
        resumeAt = history.positionOf(movie.streamUrl)

        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC000000.toInt(), Color.TRANSPARENT))
            setPadding(dp(48), dp(30), dp(48), dp(44))
            addView(label(movie.title, 26f, weight = EXTRABOLD))
            if (movie.genre.isNotEmpty()) {
                addView(label(movie.genre, 14f, COLOR_MUTED).apply { setPadding(0, dp(6), 0, 0) })
            }
        }
        playerView = PlayerView(this).apply {
            useController = true
            setShowPreviousButton(false)
            setShowNextButton(false)
            setShowSubtitleButton(true)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            contentDescription = "Pemutar video ${movie.title}"
            findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.apply {
                setPlayedColor(COLOR_ACCENT)
                setScrubberColor(COLOR_ACCENT)
            }
            // Judul muncul dan hilang bersama tombol kontrol.
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { heading.visibility = it })
        }
        retryButton = tvButton("Coba lagi") { retry() }
        errorView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(COLOR_BG)
            visibility = View.GONE
            addView(label("Video tidak bisa diputar", 28f, weight = EXTRABOLD), LinearLayout.LayoutParams(-2, -2))
            addView(
                label("Periksa koneksi internet, lalu coba lagi. Tekan Back untuk kembali.", 15f, COLOR_MUTED),
                LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, dp(12), 0, dp(24)) }
            )
            addView(retryButton, LinearLayout.LayoutParams(-2, dp(48)))
        }
        setContentView(FrameLayout(this).apply {
            addView(playerView)
            addView(heading, FrameLayout.LayoutParams(-1, -2))
            addView(errorView, FrameLayout.LayoutParams(-1, -1))
        })
    }

    // Pemutar dibuat di onStart supaya video berlanjut saat kembali dari Home.
    override fun onStart() {
        super.onStart()
        val p = ExoPlayer.Builder(this)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setTargetBufferBytes(bufferBytes(Runtime.getRuntime().maxMemory()))
                    // Sampai dua menit ke depan, selama masih muat di jatah memori di atas.
                    .setBufferDurationsMs(
                        60_000, 120_000,
                        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
                    )
                    .build()
            )
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .build()
        player = p
        playerView.player = p
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playerView.keepScreenOn = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_READY) return
                hasPlayed = true
                reconnects = 0
                playerView.setCustomErrorMessage(null)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!recover(p, error)) showError(true)
            }
        })
        tracks?.let { p.trackSelectionParameters = it }
        p.playbackParameters = speed
        p.setMediaItem(mediaItem(), resumeAt)
        p.prepare()
        p.playWhenReady = !paused
        reconnects = 0
        showError(false)
        playerView.requestFocus()
        playerView.postDelayed(savePosition, SAVE_EVERY_MS)
    }

    private fun mediaItem() = MediaItem.Builder().setUri(movie.streamUrl).setMimeType(streamType).build()

    /** Menangani galat yang tidak perlu campur tangan pengguna. */
    private fun recover(p: ExoPlayer, error: PlaybackException): Boolean {
        when (error.errorCode) {
            // Siaran langsung dijeda lebih lama daripada rekaman yang disimpan pemancarnya.
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                p.seekToDefaultPosition()
                p.prepare()
            }
            // Jenis video dikenali dari akhiran alamatnya. Bila tidak ada, dicoba satu per satu.
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> {
                if (hasPlayed) return false
                streamType = when (streamType) {
                    null -> MimeTypes.APPLICATION_M3U8
                    MimeTypes.APPLICATION_M3U8 -> MimeTypes.APPLICATION_MPD
                    else -> null
                }
                p.setMediaItem(mediaItem(), resumeAt)
                if (streamType == null) return false
                p.prepare()
            }
            // Internet yang putus sebentar tidak boleh menghentikan film yang sudah berjalan.
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> {
                if (!hasPlayed || reconnects >= RECONNECT_MS.size) return false
                playerView.setCustomErrorMessage("Internet terputus, menyambung lagi…")
                playerView.postDelayed(reconnect, RECONNECT_MS[reconnects++])
            }
            else -> return false
        }
        return true
    }

    /** Pemutar disembunyikan selama galat agar fokus remote tidak lari ke tombol di baliknya. */
    private fun showError(shown: Boolean) {
        errorView.visibility = if (shown) View.VISIBLE else View.GONE
        playerView.setCustomErrorMessage(null)
        playerView.visibility = if (shown) View.INVISIBLE else View.VISIBLE
        if (shown) retryButton.requestFocus()
    }

    private fun retry() {
        showError(false)
        playerView.requestFocus()
        reconnects = 0
        player?.let { p ->
            // Siaran langsung yang tertinggal terlalu jauh hanya bisa dilanjutkan dari posisi terkini.
            if (p.isCurrentMediaItemLive) p.seekToDefaultPosition()
            p.prepare()
        }
    }

    private fun recordPosition() {
        val p = player ?: return
        if (!p.isCurrentMediaItemLive) history.record(movie, p.currentPosition, p.duration)
    }

    // Tombol remote selalu sampai ke kontrol pemutar, di mana pun fokus berada.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK && errorView.visibility != View.VISIBLE) {
            if (playerView.dispatchKeyEvent(event)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        player?.let { p ->
            playerView.removeCallbacks(savePosition)
            playerView.removeCallbacks(reconnect)
            recordPosition()
            resumeAt = if (p.isCurrentMediaItemLive) C.TIME_UNSET else p.currentPosition
            paused = !p.playWhenReady
            tracks = p.trackSelectionParameters
            speed = p.playbackParameters
            playerView.player = null
            p.release()
        }
        player = null
    }
}
