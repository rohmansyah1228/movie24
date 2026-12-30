package id.tubapustaka.tubamovietv

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

class SettingsActivity : Activity() {
    private lateinit var updateButton: TextView
    private lateinit var status: TextView
    private val updates by lazy { Updates(this) }
    private var available: Update? = null
    private var busy = false

    private var downloaded = false

    private val downloadFinished = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val update = available ?: return
            if (!busy && !downloaded) updates.find(update)?.let { showDownload(update, it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sources = tvButton("Kelola sumber", R.drawable.ic_list_add) {
            startActivity(Intent(this, SourceSettingsActivity::class.java))
        }
        val films = tvButton("Perbarui daftar film", R.drawable.ic_refresh) {
            SiteFilmStore(this).expire()
            Toast.makeText(this, "Daftar film dibaca ulang saat Anda kembali ke beranda", Toast.LENGTH_LONG).show()
        }
        updateButton = tvButton("Periksa pembaruan", R.drawable.ic_download) { press() }
        status = label("", 14f, COLOR_MUTED).apply { setLineSpacing(0f, 1.25f) }

        val p2p = P2p(this)
        fun p2pText() = if (p2p.allowed) "Berbagi P2P: nyala" else "Berbagi P2P: mati"
        val sharing = tvButton(p2pText()) {}
        sharing.setOnClickListener {
            p2p.allowed = !p2p.allowed
            sharing.text = p2pText()
        }

        val left = column("Film") {
            addView(sources, button())
            addView(films, button())
            addView(note("Aplikasi membaca ulang situs Anda setiap 3 jam. Tekan ini bila ingin lebih cepat."))
            addView(sharing, button().apply { topMargin = dp(12) })
            addView(note("Mati lebih hemat memori dan internet. Nyalakan bila player P2P tidak mau memutar. Berlaku saat film dibuka lagi."))
        }
        val right = column("Aplikasi") {
            addView(label("Movie 24 versi ${updates.installedVersion}", 15f))
            addView(updateButton, button().apply { topMargin = dp(14) })
            addView(status, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4), dp(4), 0, 0) })
            LastStop(context).describe()?.let { addView(note(it)) }
            MemoryLog(context).describe()?.let { addView(note(it)) }
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(COLOR_BG)
            isFocusable = false
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(48), dp(36), dp(48), dp(24))
                addView(label("Pengaturan", 28f, weight = EXTRABOLD))
                addView(LinearLayout(context).apply {
                    addView(left, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(44) })
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            })
        })
        hideSystemBars()
        findViewById<View>(android.R.id.content).avoidCutoutAndKeyboard()
        // Siaran ini datang dari sistem, jadi penerimanya harus terbuka; isinya diperiksa ulang ke sistem.
        ContextCompat.registerReceiver(
            this, downloadFinished, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED
        )
        sources.requestFocus()
    }

    override fun onDestroy() {
        unregisterReceiver(downloadFinished)
        super.onDestroy()
    }

    private fun press() {
        val update = available
        when {
            busy -> Unit
            downloaded -> openDownloads()
            update == null -> check()
            else -> {
                val current = updates.find(update)
                if (current == null) download(update) else showDownload(update, current)
                if (current?.running == true) openDownloads()
            }
        }
    }

    private fun check() {
        busy = true
        showStatus("Memeriksa…")
        Network.run({ updates.check() }) { result ->
            busy = false
            if (!isDestroyed) result.fold(::showUpdate) { showStatus("Gagal: ${it.message ?: "periksa koneksi internet"}") }
        }
    }

    private fun showUpdate(update: Update?) {
        available = update
        if (update == null) {
            showStatus("Sudah versi terbaru.")
        } else {
            updateButton.text = "Unduh ${update.version}"
            showStatus("Versi ${update.version} tersedia. ${update.notes}".trim())
            // Unduhan dari kunjungan sebelumnya dilanjutkan, bukan diulang.
            updates.find(update)?.let { showDownload(update, it) }
        }
    }

    private fun download(update: Update) {
        runCatching { updates.download(update) }
            .onSuccess { showStatus(DOWNLOADING) }
            .onFailure { showStatus("Gagal: ${it.message ?: "perangkat ini tidak bisa mengunduh"}") }
    }

    private fun showDownload(update: Update, download: Download) {
        if (download.running) {
            showStatus(DOWNLOADING)
            return
        }
        busy = true
        showStatus("Memeriksa berkas…")
        Network.run({ updates.verify(download.id, update) }) { result ->
            busy = false
            downloaded = result.getOrDefault(false)
            if (isDestroyed) return@run
            if (downloaded) {
                updateButton.text = "Buka folder unduhan"
                showStatus("Selesai diunduh. Ketuk notifikasinya, atau buka ${update.file} di folder Download, lalu pasang.")
            } else {
                showStatus("Unduhan gagal atau berkasnya sudah dihapus. Tekan tombolnya untuk mengunduh lagi.")
            }
        }
    }

    private fun openDownloads() {
        runCatching { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
            .onFailure { showStatus("Buka folder Download lewat aplikasi pengelola berkas.") }
    }

    private fun showStatus(text: String) {
        status.text = text
    }

    private fun column(title: String, content: LinearLayout.() -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(label(title, 17f, weight = SEMIBOLD).apply { setPadding(0, 0, 0, dp(14)) })
        content()
    }

    private fun button() = LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(12) }

    private fun note(text: String) = label(text, 13f, COLOR_MUTED).apply {
        setLineSpacing(0f, 1.25f)
        setPadding(dp(4), dp(4), 0, 0)
    }

    private companion object {
        const val DOWNLOADING = "Mengunduh… Kemajuannya terlihat di notifikasi."
    }
}
