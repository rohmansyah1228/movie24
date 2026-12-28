package id.tubapustaka.tubamovietv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class SourceSettingsActivity : Activity() {
    private lateinit var nameInput: EditText
    private lateinit var urlInput: EditText
    private lateinit var typeButton: TextView
    private lateinit var typeHint: TextView
    private lateinit var saveButton: TextView
    private lateinit var sourceList: LinearLayout
    private val sources by lazy { SourceStore(this) }
    private var type = SourceType.WEB
    private var editingId: String? = null
    private var editingPage = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        nameInput = input("Nama, misalnya Koleksi Saya", InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        urlInput = input("", InputType.TYPE_TEXT_VARIATION_URI)
        typeButton = tvButton("") {
            // Halaman film hanya berasal dari tombol Simpan di browser.
            val choices = if (editingPage) SourceType.entries else SourceType.entries - SourceType.PAGE
            type = choices[(choices.indexOf(type) + 1) % choices.size]
            showForm()
        }
        typeHint = label("", 13f, COLOR_MUTED).apply { setLineSpacing(0f, 1.25f) }
        saveButton = tvButton("") { saveSource() }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("Kelola sumber", 28f, weight = EXTRABOLD))
            addView(nameInput, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(24) })
            addView(urlInput, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) })
            addView(typeButton, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) })
            addView(typeHint, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4), dp(12), 0, dp(20)) })
            addView(saveButton, LinearLayout.LayoutParams(-1, dp(48)))
        }
        sourceList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val saved = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("Tersimpan", 17f, weight = SEMIBOLD).apply { setPadding(0, dp(10), 0, dp(12)) })
            addView(sourceList)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(COLOR_BG)
            isFocusable = false
            isVerticalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                setPadding(dp(48), dp(36), dp(48), dp(24))
                addView(form, LinearLayout.LayoutParams(dp(330), -2))
                addView(saved, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(44) })
            })
        })
        hideSystemBars()
        findViewById<View>(android.R.id.content).avoidCutoutAndKeyboard()
        showForm()
        showSources()
        nameInput.requestFocus()
    }

    private fun showForm() {
        val catalog = type == SourceType.CATALOG
        val (name, hint) = when (type) {
            SourceType.CATALOG -> "Katalog film" to "Berkas JSON berisi daftar film Anda. Filmnya tampil di beranda."
            SourceType.WEB -> "Situs web" to "Film di halaman depannya tampil di beranda, dan diputar di situsnya."
            SourceType.PAGE -> "Halaman film" to "Satu film yang Anda simpan dari browser. Tampil sebagai kartu di beranda."
        }
        typeButton.text = "Jenis: $name"
        typeHint.text = hint
        urlInput.hint = if (catalog) "contoh.com/katalog.json" else "vidio.com"
        saveButton.text = if (editingId == null) "Tambah sumber" else "Simpan perubahan"
    }

    private fun showSources() {
        sourceList.removeAllViews()
        val saved = sources.all()
        if (saved.isEmpty()) {
            sourceList.addView(label("Belum ada sumber. Isi formulir di kiri untuk menambahkan.", 14f, COLOR_MUTED))
        }
        saved.forEach { source ->
            val catalog = source.type == SourceType.CATALOG
            sourceList.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(COLOR_CARD, 14)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                addView(oneLine(source.name, 16f, COLOR_TEXT, SEMIBOLD))
                addView(oneLine("${when (source.type) { SourceType.CATALOG -> "Katalog"; SourceType.WEB -> "Situs"; SourceType.PAGE -> "Film" }}  •  ${source.url.substringAfter("://")}", 13f, COLOR_MUTED, NORMAL)
                    .apply { setPadding(0, dp(5), 0, dp(12)) })
                addView(LinearLayout(context).apply {
                    addView(if (catalog) tvButton("Uji") { testCatalog(source) } else tvButton("Buka") { openWeb(source) }, rowButtonParams())
                    addView(tvButton("Ubah") { edit(source) }, rowButtonParams())
                    addView(tvButton("Hapus") { confirmDelete(source) }, rowButtonParams())
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        }
    }

    private fun oneLine(value: String, size: Float, color: Int, weight: Int) = label(value, size, color, weight).apply {
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun rowButtonParams() = LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(10) }

    private fun saveSource() {
        val url = typedUrlOrNull(urlInput.text.toString())
        if (url == null) {
            urlInput.error = "Masukkan alamat HTTPS yang valid"
            urlInput.requestFocus()
            return
        }
        val name = nameInput.text.toString().trim().ifEmpty { "Sumber streaming" }
        val old = sources.all().firstOrNull { it.id == editingId }
        val image = old?.imageUrl?.takeIf { old.url == url && type == SourceType.PAGE }
        sources.save(Source(old?.id ?: SourceStore.newId(), name, url, type, image))
        Toast.makeText(this, "Sumber berhasil disimpan", Toast.LENGTH_SHORT).show()
        clearForm()
        showSources()
    }

    private fun edit(source: Source) {
        editingId = source.id
        type = source.type
        editingPage = source.type == SourceType.PAGE
        nameInput.setText(source.name)
        urlInput.setText(source.url)
        showForm()
        nameInput.requestFocus()
    }

    private fun clearForm() {
        editingId = null
        editingPage = false
        type = SourceType.WEB
        nameInput.setText("")
        urlInput.setText("")
        urlInput.error = null
        showForm()
    }

    private fun confirmDelete(source: Source) {
        AlertDialog.Builder(this)
            .setMessage("Hapus sumber \"${source.name}\"?")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                sources.delete(source.id)
                if (editingId == source.id) clearForm()
                showSources()
                nameInput.requestFocus()
            }
            .show()
    }

    private fun openWeb(source: Source) {
        startActivity(Intent(this, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, source.url))
    }

    private fun testCatalog(source: Source) {
        Toast.makeText(this, "Memeriksa katalog…", Toast.LENGTH_SHORT).show()
        Network.run({ Catalog.load(source.url) }) { result ->
            if (isDestroyed) return@run
            val message = result.fold(
                { "${it.size} film valid ditemukan" },
                { "Katalog gagal dimuat: ${it.message}" }
            )
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun input(hintText: String, variation: Int) = EditText(this).apply {
        hint = hintText
        inputType = InputType.TYPE_CLASS_TEXT or variation
        styleAsTvField()
    }

    private companion object {
        val COLOR_CARD = Color.rgb(27, 24, 37)
    }
}
