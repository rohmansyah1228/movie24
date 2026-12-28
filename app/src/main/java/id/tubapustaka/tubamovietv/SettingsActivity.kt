package id.tubapustaka.tubamovietv

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

class SettingsActivity : Activity() {
    private lateinit var repoInput: EditText
    private lateinit var updateButton: TextView
    private lateinit var status: TextView
    private val updates by lazy { Updates(this) }
    private var available: Update? = null
    private var busy = false

    private val installStatus = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = showInstallStatus(intent)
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
        updateButton = tvButton("Periksa pembaruan", R.drawable.ic_download) { available?.let(::download) ?: check() }
        repoInput = EditText(this).apply {
            hint = "nama/repositori di GitHub"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            styleAsTvField()
            setText(updates.repo)
        }
        status = label("", 14f, COLOR_MUTED).apply { setLineSpacing(0f, 1.25f) }

        val left = column("Film") {
            addView(sources, button())
            addView(films, button())
            addView(note("Aplikasi membaca ulang situs Anda setiap 3 jam. Tekan ini bila ingin lebih cepat."))
        }
        val right = column("Aplikasi") {
            addView(label("Movie 24 versi ${updates.installedVersion}", 15f))
            addView(repoInput, button().apply { topMargin = dp(14) })
            addView(updateButton, button())
            addView(status, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4), dp(4), 0, 0) })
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
        ContextCompat.registerReceiver(this, installStatus, IntentFilter(Updates.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
        sources.requestFocus()
    }

    override fun onDestroy() {
        unregisterReceiver(installStatus)
        super.onDestroy()
    }

    private fun check() {
        if (busy) return
        val repo = Updates.repoOrNull(repoInput.text.toString())
        if (repo == null) {
            repoInput.error = "Tulis seperti nama/repositori"
            repoInput.requestFocus()
            return
        }
        repoInput.setText(repo)
        updates.repo = repo
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(repoInput.windowToken, 0)
        work("Memeriksa…", { updates.check(repo) }) { update ->
            available = update
            if (update == null) {
                showStatus("Sudah versi terbaru.")
            } else {
                updateButton.text = "Unduh dan pasang ${update.version}"
                showStatus("Versi ${update.version} tersedia.")
            }
        }
    }

    private fun download(update: Update) {
        if (busy) return
        val progress = { percent: Int -> runOnUiThread { if (busy) showStatus("Mengunduh $percent%") } }
        work("Mengunduh…", { updates.download(update, progress); updates.install() }) {
            showStatus("Ikuti petunjuk Android untuk memasang.")
        }
    }

    private fun <T> work(message: String, action: () -> T, done: (T) -> Unit) {
        busy = true
        showStatus(message)
        Network.run(action) { result ->
            busy = false
            if (!isDestroyed) result.fold(done) { showStatus("Gagal: ${it.message ?: "periksa koneksi internet"}") }
        }
    }

    private fun showInstallStatus(intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { startActivity(confirm) }.onFailure { showStatus("Perangkat ini tidak mengizinkan pemasangan aplikasi.") }
            }
            PackageInstaller.STATUS_SUCCESS -> showStatus("Pembaruan terpasang.")
            PackageInstaller.STATUS_FAILURE_ABORTED -> showStatus("Pemasangan dibatalkan.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                showStatus("Gagal: APK itu ditandatangani dengan kunci berbeda atau tidak cocok dengan perangkat ini.")
            else -> showStatus("Pemasangan gagal: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "tidak diketahui"}")
        }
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
}
