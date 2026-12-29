package id.tubapustaka.tubamovietv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView

class MainActivity : Activity() {
    private class Row(val section: LinearLayout, val heading: TextView, val list: RecyclerView, val adapter: MovieAdapter) {
        var name = ""
        var button: TextView? = null
    }

    /** Poster tegak satu situs dikumpulkan di barisnya sendiri agar tidak terpotong. */
    private class SiteRows(val wide: Row, val tall: Row)

    private val sources by lazy { SourceStore(this) }
    private val history by lazy { HistoryStore(this) }
    private val watchSpot by lazy { WatchSpot(this) }
    private lateinit var backdrop: ImageView
    private lateinit var heroTitle: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroText: TextView
    private lateinit var rows: LinearLayout
    private lateinit var siteTiles: LinearLayout
    private lateinit var historyRow: Row
    private lateinit var savedRow: Row
    private lateinit var freeRow: Row
    private val sourceRows = mutableListOf<Row>()
    private val siteRows = mutableMapOf<String, SiteRows>()
    private lateinit var siteLoader: SiteFilmLoader
    private val siteFilms by lazy { SiteFilmStore(this) }
    private var remoteUsed = false
    private var shownSources: List<Source>? = null
    private var shownCard: MovieCard? = null
    private var browserOpened = false
    private var postersReleased = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        // Layar HP lebih pendek daripada TV; ringkasan dipersingkat agar satu baris film tetap utuh.
        val short = resources.configuration.screenHeightDp < SHORT_SCREEN
        val screen = FrameLayout(this).apply { setBackgroundColor(COLOR_BG) }
        siteLoader = SiteFilmLoader(screen) { url, films ->
            if (films.isNotEmpty()) siteFilms.save(url, films)
            showSiteFilms(url, loading = false)
        }
        // Menutupi halaman situs yang sedang dibaca di lapisan paling bawah.
        screen.addView(View(this).apply {
            setBackgroundColor(COLOR_BG)
            // Tanpa ini sentuhan di bagian kosong beranda menembus dan menekan tautan di situs itu.
            setOnTouchListener { _, _ -> true }
        }, FrameLayout.LayoutParams(-1, -1))
        addBackdrop(screen)
        screen.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(makeTopBar(), LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(if (short) 12 else 24) })
            addView(makeHero(if (short) 1 else 2), LinearLayout.LayoutParams(-1, dp(if (short) 106 else 156)))
            addView(makeRows(), LinearLayout.LayoutParams(-1, 0, 1f))
        })
        setContentView(screen)
        focusFirstRow()
    }

    /** Selama remote belum dipakai, baris teratas yang terisi menjadi pilihan awal. */
    private fun focusFirstRow() {
        // Kartu RecyclerView baru ada setelah layout.
        rows.post {
            if (remoteUsed || window.decorView.isInTouchMode) return@post
            allRows()
                .firstOrNull { it.adapter.itemCount > 0 }?.list?.requestFocus()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        remoteUsed = true
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        refreshHistory()
        refreshSources()
        // Sampul film yang baru disimpan bisa selesai diperiksa setelah beranda tampil.
        sources.onChange(::refreshSources)
        siteLoader.load(siteRows.keys.filterNot { siteFilms.isFresh(it) })
        // Mode sentuh baru diketahui pasti setelah layar terpasang.
        rows.post(::showFirstCard)
    }

    override fun onStart() {
        super.onStart()
        browserOpened = false
        if (!postersReleased) return
        postersReleased = false
        allRows().forEach { it.adapter.restorePosters() }
        shownCard?.let(::showHero)
    }

    /** Beranda yang tertutup browser tidak perlu gambar; memorinya lebih berguna untuk film. */
    override fun onStop() {
        super.onStop()
        if (!browserOpened) return
        postersReleased = true
        allRows().forEach { it.adapter.releasePosters() }
        Posters.clear(backdrop)
        Posters.forget()
    }

    private fun allRows() = listOf(historyRow, savedRow) + sourceRows + freeRow

    override fun onPause() {
        sources.onChange(null)
        siteLoader.stop()
        super.onPause()
    }

    /** Dengan layar sentuh tidak ada kartu terfokus, jadi kartu pertama yang ditampilkan. */
    private fun showFirstCard() {
        if (!window.decorView.isInTouchMode && heroTitle.text.isNotEmpty()) return
        allRows()
            .firstNotNullOfOrNull { it.adapter.currentList.firstOrNull() }?.let(::showHero)
    }

    /** Gambar film yang sedang dipilih, memudar ke warna latar di kiri dan bawah. */
    private fun addBackdrop(screen: FrameLayout) {
        fun fade(from: GradientDrawable.Orientation, vararg colors: Int) =
            View(this).apply { background = GradientDrawable(from, colors) }

        backdrop = PosterView(this)
        val clear = Color.argb(0, Color.red(COLOR_BG), Color.green(COLOR_BG), Color.blue(COLOR_BG))
        val half = Color.argb(150, Color.red(COLOR_BG), Color.green(COLOR_BG), Color.blue(COLOR_BG))
        screen.addView(FrameLayout(this).apply {
            addView(backdrop, FrameLayout.LayoutParams(-1, -1))
            addView(fade(GradientDrawable.Orientation.LEFT_RIGHT, COLOR_BG, half, clear), FrameLayout.LayoutParams(-1, -1))
            addView(fade(GradientDrawable.Orientation.BOTTOM_TOP, COLOR_BG, clear), FrameLayout.LayoutParams(-1, dp(190), Gravity.BOTTOM))
        }, FrameLayout.LayoutParams(dp(640), dp(360), Gravity.TOP or Gravity.END))
    }

    private fun makeTopBar() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(SIDE), 0, dp(SIDE), 0)
        addView(ImageView(context).apply {
            setImageResource(R.drawable.logo)
            contentDescription = getString(R.string.app_name)
        }, LinearLayout.LayoutParams(-2, dp(34)))
        addView(tvButton("Buka browser", R.drawable.ic_globe) { openBrowser(null) }, LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(28) })
        addView(
            tvButton("Kelola sumber", R.drawable.ic_list_add) { open(SourceSettingsActivity::class.java) },
            LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(12) }
        )
        addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        addView(tvButton("Pengaturan", R.drawable.ic_settings) { open(SettingsActivity::class.java) }, LinearLayout.LayoutParams(-2, dp(40)))
    }

    private fun makeHero(lines: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.BOTTOM
        setPadding(dp(SIDE), 0, 0, dp(14))
        heroTitle = label("", 34f, weight = EXTRABOLD).apply {
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
        }
        heroMeta = label("", 14f, COLOR_ACCENT, SEMIBOLD).apply { isSingleLine = true }
        heroText = label("", 14f, COLOR_MUTED).apply {
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.25f)
        }
        listOf(heroTitle, heroMeta, heroText).forEach {
            addView(it, LinearLayout.LayoutParams(dp(470), -2).apply { topMargin = dp(8) })
        }
    }

    private fun showHero(title: String, meta: String, text: String) {
        heroTitle.text = title
        heroMeta.text = meta
        heroText.text = text
        heroMeta.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE
        heroText.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showHero(card: MovieCard) {
        val movie = card.movie
        shownCard = card
        showHero(movie.title, card.note ?: movie.genre, movie.description)
        backdrop.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, placeholderColors(movie.title))
        Posters.show(backdrop, movie, dp(640))
    }

    private fun showHero(source: Source) {
        shownCard = null
        showHero(source.name, "Situs web", Uri.parse(source.url).host.orEmpty())
        backdrop.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, placeholderColors(source.name))
        Posters.clear(backdrop)
    }

    private fun makeRows(): View {
        rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(24))
        }
        historyRow = makeRow("Lanjutkan menonton", onClick = { if (it.webPage) openSaved(it) else play(it) }) { movie ->
            if (movie.webPage) watchSpot.clear() else history.remove(movie.streamUrl)
            refreshHistory()
            Toast.makeText(this, "Dihapus dari Lanjutkan menonton", Toast.LENGTH_SHORT).show()
        }
        savedRow = makeRow("Disimpan dari situs", onClick = ::openSaved) { page ->
            sources.all().firstOrNull { it.url == page.streamUrl }?.let { sources.delete(it.id) }
            refreshSources()
            Toast.makeText(this, "Dihapus dari beranda", Toast.LENGTH_SHORT).show()
        }
        freeRow = makeRow("Film gratis")
        freeRow.adapter.submitList(FreeMovies.all.map { MovieCard(it) })
        siteTiles = LinearLayout(this).apply {
            setPadding(dp(SIDE), dp(10), dp(SIDE), dp(6))
            clipChildren = false
            clipToPadding = false
        }
        rows.addView(historyRow.section)
        rows.addView(savedRow.section)
        rows.addView(freeRow.section)
        rows.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(makeHeading("Situs"))
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                isFocusable = false
                addView(siteTiles)
            })
        })
        return RowScroller(this).apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
            addView(rows)
        }
    }

    private fun refreshHistory() {
        val cards = history.all().map {
            val minutes = ((it.durationMs - it.positionMs) / 60_000).coerceAtLeast(1)
            MovieCard(it.movie, it.positionMs.toFloat() / it.durationMs, "Sisa $minutes menit  •  Tahan OK untuk menghapus")
        }
        val page = watchSpot.last()?.let { (movie, progress) ->
            val poster = sources.all().firstOrNull { it.url == movie.streamUrl }?.imageUrl ?: siteFilms.posterOf(movie.streamUrl)
            MovieCard(movie.copy(posterUrl = poster), progress, "Sisa ${watchSpot.minutesLeft()} menit  •  Tahan OK untuk menghapus")
        }
        showCards(historyRow, listOfNotNull(page) + cards)
    }

    /** Baris kosong disembunyikan. */
    private fun showCards(row: Row, cards: List<MovieCard>) {
        val focused = row.list.hasFocus()
        submit(row, cards)
        row.section.visibility = if (cards.isEmpty()) View.GONE else View.VISIBLE
        if (cards.isEmpty() && focused) freeRow.list.requestFocus()
    }

    /** Mengganti isi baris tanpa melempar fokus remote keluar dari baris itu. */
    private fun submit(row: Row, cards: List<MovieCard>) {
        val focused = row.list.focusedChild?.let(row.list::getChildAdapterPosition)
        row.adapter.submitList(cards) {
            showFirstCard()
            focusFirstRow()
            // Saat kartu terfokus dihapus, Android memindahkan fokus ke tombol di puncak layar.
            if (focused != null && cards.isNotEmpty()) row.list.post {
                if (row.list.focusedChild != null) return@post
                row.list.findViewHolderForAdapterPosition(focused.coerceIn(cards.indices))?.itemView?.requestFocus()
            }
        }
    }

    private fun refreshSources() {
        val current = sources.all()
        val (pages, others) = current.partition { it.type == SourceType.PAGE }
        showCards(savedRow, pages.asReversed().map {
            MovieCard(Movie(it.name, hostOf(it.url), "", it.url, it.imageUrl, webPage = true), note = "${hostOf(it.url)}  •  Tahan OK untuk menghapus")
        })
        // Menyimpan film tidak mengubah baris situs; membangunnya ulang hanya membuat fokus melompat.
        if (others == shownSources) return
        shownSources = others

        val sites = others.filter { it.type == SourceType.WEB }
        val hadFocus = siteTiles.hasFocus()
        siteTiles.removeAllViews()
        sites.forEach { source ->
            siteTiles.addView(siteTile(source.name, R.drawable.ic_globe, { showHero(source) }) { openSite(source.url) })
        }
        siteTiles.addView(siteTile("Tambah situs", R.drawable.ic_list_add, {
            showHero("Tambah situs", "", "Simpan situs streaming resmi supaya film di halaman depannya tampil di beranda.")
            shownCard = null
            backdrop.background = null
            Posters.clear(backdrop)
        }) { open(SourceSettingsActivity::class.java) })
        // Sumber berubah lewat pengaturan, jadi fokus dikembalikan ke ubin pembukanya.
        if (hadFocus) siteTiles.getChildAt(siteTiles.childCount - 1).requestFocus()

        val rowHadFocus = sourceRows.any { it.section.hasFocus() }
        sourceRows.forEach { rows.removeView(it.section) }
        sourceRows.clear()
        siteRows.clear()
        siteFilms.keepOnly(sites.map { it.url })
        others.forEach { if (it.type == SourceType.WEB) addSiteRow(it) else addCatalogRow(it) }
        if (rowHadFocus) freeRow.list.requestFocus()
    }

    /** Baris film dari satu sumber; tombolnya hanya tampak bila daftar filmnya kosong. */
    private fun addSourceRow(source: Source, button: String, onClick: (Movie) -> Unit): Row {
        val row = placeSourceRow(makeRow(source.name, onClick = onClick))
        row.name = source.name
        row.button = tvButton(button) {}
        row.section.addView(
            row.button, LinearLayout.LayoutParams(-2, dp(40)).apply { setMargins(dp(SIDE), dp(8), 0, dp(12)) }
        )
        return row
    }

    private fun placeSourceRow(row: Row): Row {
        rows.addView(row.section, rows.indexOfChild(freeRow.section))
        sourceRows += row
        return row
    }

    /** [message] ditampilkan di judul baris bila belum ada film; tombol hanya ada bila [failed]. */
    private fun fillSourceRow(row: Row, cards: List<MovieCard>, message: String, failed: Boolean) {
        val button = row.button ?: return
        val buttonHadFocus = button.hasFocus()
        submit(row, cards)
        row.list.visibility = if (cards.isEmpty()) View.GONE else View.VISIBLE
        row.heading.text = if (cards.isEmpty()) "${row.name}  •  $message" else row.name
        if (cards.isNotEmpty() && buttonHadFocus) row.list.post { row.list.requestFocus() }
        button.visibility = if (cards.isEmpty() && failed) View.VISIBLE else View.GONE
    }

    private fun addSiteRow(source: Source) {
        if (source.url in siteRows) return
        val short = resources.configuration.screenHeightDp < SHORT_SCREEN
        val tall = placeSourceRow(makeRow(source.name, CardSize.tall(short), ::openSaved))
        val row = addSourceRow(source, "Buka situs", ::openSaved)
        row.button?.setOnClickListener { openSite(source.url) }
        siteRows[source.url] = SiteRows(row, tall)
        showSiteFilms(source.url, loading = true)
    }

    private fun showSiteFilms(url: String, loading: Boolean) {
        val site = siteRows[url] ?: return
        val (tall, wide) = siteFilms.films(url).map { MovieCard(it) }.partition { it.movie.tall }
        val hadFocus = site.wide.section.hasFocus() || site.tall.section.hasFocus()
        val message = if (loading) "membaca daftar film…" else "daftar film tidak terbaca"
        fillSourceRow(site.wide, wide, message, failed = !loading)
        submit(site.tall, tall)
        if (tall.isNotEmpty() && wide.isNotEmpty()) site.wide.heading.text = "${site.wide.name}  •  Lainnya"
        site.tall.section.visibility = if (tall.isEmpty()) View.GONE else View.VISIBLE
        // Pesan dan tombol di baris biasa hanya perlu bila tidak ada film sama sekali.
        site.wide.section.visibility = if (wide.isEmpty() && tall.isNotEmpty()) View.GONE else View.VISIBLE
        if (hadFocus && tall.isNotEmpty()) rows.post {
            if (!site.wide.section.hasFocus() && !site.tall.section.hasFocus()) {
                site.tall.list.requestFocus()
            }
        }
    }

    private fun addCatalogRow(source: Source) {
        val row = addSourceRow(source, "Coba lagi", ::play)
        fun load() {
            fillSourceRow(row, emptyList(), "memuat…", failed = row.button?.hasFocus() == true)
            Network.run({ Catalog.load(source.url) }) { result ->
                // Baris bisa sudah diganti karena daftar sumber berubah selama unduhan.
                if (isDestroyed || row !in sourceRows) return@run
                val message = if (result.isFailure) "gagal dimuat" else "tidak ada film yang valid"
                fillSourceRow(row, result.getOrNull().orEmpty().map { MovieCard(it) }, message, failed = true)
            }
        }
        row.button?.setOnClickListener { load() }
        load()
    }

    private fun makeHeading(value: String) = label(value, 17f, weight = SEMIBOLD).apply {
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(SIDE), dp(8), dp(SIDE), dp(2))
    }

    private fun makeRow(
        title: String, size: CardSize = CardSize.WIDE, onClick: (Movie) -> Unit = ::play, onLongClick: ((Movie) -> Unit)? = null
    ): Row {
        val adapter = MovieAdapter(::showHero, onClick, onLongClick, size)
        val heading = makeHeading(title)
        val list = RecyclerView(this).apply {
            layoutManager = RowLayoutManager(context)
            this.adapter = adapter
            itemAnimator = null
            clipToPadding = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            // Ruang ekstra agar kartu yang membesar saat fokus tidak terpotong.
            setPadding(dp(SIDE), dp(10), dp(SIDE), dp(8))
        }
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(heading)
            addView(list, LinearLayout.LayoutParams(-1, dp(size.height + 18)))
        }
        return Row(section, heading, list, adapter)
    }

    private fun open(screen: Class<out Activity>) = startActivity(Intent(this, screen))

    private fun openSaved(page: Movie) = openSite(page.streamUrl)

    private fun openSite(url: String) = openBrowser(url)

    private fun openBrowser(url: String?) {
        browserOpened = true
        startActivity(Intent(this, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, url))
    }

    private fun play(movie: Movie) {
        startActivity(
            Intent(this, PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_MOVIE, movie.toJson().toString())
        )
    }

    private companion object {
        const val SIDE = 48
        const val SHORT_SCREEN = 480
    }
}
