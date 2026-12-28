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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
class PlayerActivity : Activity() {
    companion object {
        const val EXTRA_MOVIE = "movie"
    }

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var errorView: View
    private lateinit var retryButton: View
    private lateinit var movie: Movie
    private val history by lazy { HistoryStore(this) }
    private var resumeAt = 0L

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

            override fun onPlayerError(error: PlaybackException) {
                errorView.visibility = View.VISIBLE
                retryButton.requestFocus()
            }
        })
        p.setMediaItem(MediaItem.fromUri(movie.streamUrl), resumeAt)
        p.prepare()
        p.playWhenReady = true
        errorView.visibility = View.GONE
        playerView.requestFocus()
    }

    private fun retry() {
        errorView.visibility = View.GONE
        playerView.requestFocus()
        player?.let { p ->
            // Siaran langsung yang tertinggal terlalu jauh hanya bisa dilanjutkan dari posisi terkini.
            if (p.isCurrentMediaItemLive) p.seekToDefaultPosition()
            p.prepare()
        }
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
            if (p.isCurrentMediaItemLive) {
                resumeAt = C.TIME_UNSET
            } else {
                resumeAt = p.currentPosition
                history.record(movie, p.currentPosition, p.duration)
            }
            playerView.player = null
            p.release()
        }
        player = null
    }
}
