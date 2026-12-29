package id.tubapustaka.tubamovietv

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

/** Baris film: kiri/kanan di ujung baris tetap di tempat, tidak melompat ke baris lain. */
class RowLayoutManager(context: Context) : LinearLayoutManager(context, HORIZONTAL, false) {
    override fun onInterceptFocusSearch(focused: View, direction: Int): View? {
        val card = findContainingItemView(focused) ?: return null
        val atEdge = when (direction) {
            View.FOCUS_LEFT -> getPosition(card) == 0
            View.FOCUS_RIGHT -> getPosition(card) == itemCount - 1
            else -> false
        }
        return if (atEdge) focused else null
    }
}

/** Kartu membesar dan [frame] diberi bingkai saat terfokus. */
fun View.highlightOnFocus(frame: View, onChange: (Boolean) -> Unit) = setOnFocusChangeListener { v, focused ->
    val scale = if (focused) 1.06f else 1f
    v.animate().scaleX(scale).scaleY(scale).setDuration(140).start()
    v.elevation = if (focused) context.dp(8).toFloat() else 0f
    frame.foreground = if (focused) GradientDrawable().apply {
        cornerRadius = context.dp(MovieAdapter.CARD_RADIUS).toFloat()
        setStroke(context.dp(3), COLOR_ACCENT)
    } else null
    onChange(focused)
}

/** [progress] berisi 0..1 untuk film yang belum selesai ditonton; [note] menggantikan genre di beranda. */
data class MovieCard(val movie: Movie, val progress: Float? = null, val note: String? = null)

/** Ukuran kartu dalam dp. */
class CardSize(val width: Int, val posterHeight: Int, val titleLines: Int) {
    val height = posterHeight + 16 + 16 * titleLines

    companion object {
        val WIDE = CardSize(208, 117, 1)

        /** Untuk poster tegak. Layar HP pendek, jadi kartunya lebih kecil agar tetap utuh. */
        fun tall(short: Boolean) = if (short) CardSize(96, 144, 2) else CardSize(132, 198, 2)
    }
}

class MovieAdapter(
    private val onFocused: (MovieCard) -> Unit,
    private val onClick: (Movie) -> Unit,
    private val onLongClick: ((Movie) -> Unit)? = null,
    private val size: CardSize = CardSize.WIDE
) : ListAdapter<MovieCard, MovieAdapter.Holder>(Diff) {

    class Holder(
        val card: LinearLayout,
        val frame: FrameLayout,
        val poster: ImageView,
        val placeholder: TextView,
        val title: TextView,
        val watched: View,
        val remaining: View,
        val progressBar: View
    ) : RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context = parent.context
        val poster = PosterView(context, keepWhole = true)
        val placeholder = context.label("", if (size.titleLines > 1) 13f else 20f, weight = EXTRABOLD).apply {
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.BOTTOM
            setPadding(context.dp(12), context.dp(12), context.dp(10), context.dp(14))
        }
        val title = context.label("", if (size.titleLines > 1) 13f else 14f, COLOR_MUTED, SEMIBOLD).apply {
            maxLines = size.titleLines
            ellipsize = TextUtils.TruncateAt.END
            setPadding(context.dp(2), context.dp(9), context.dp(2), 0)
        }
        val watched = View(context).apply { background = context.rounded(COLOR_ACCENT, 2) }
        val remaining = View(context)
        val progressBar = LinearLayout(context).apply {
            background = context.rounded(0x99000000.toInt(), 2)
            addView(watched, LinearLayout.LayoutParams(0, -1, 0f))
            addView(remaining, LinearLayout.LayoutParams(0, -1, 1f))
        }
        val frame = FrameLayout(context).apply {
            clipToOutline = true
            addView(placeholder, FrameLayout.LayoutParams(-1, -1))
            addView(poster, FrameLayout.LayoutParams(-1, -1))
            addView(progressBar, FrameLayout.LayoutParams(-1, context.dp(5), Gravity.BOTTOM).apply {
                setMargins(context.dp(12), 0, context.dp(12), context.dp(12))
            })
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(context.dp(size.width), context.dp(size.height)).apply {
                marginEnd = context.dp(16)
            }
            isFocusable = true
            // Fokus digambar sendiri lewat bingkai poster.
            defaultFocusHighlightEnabled = false
            addView(frame, LinearLayout.LayoutParams(-1, context.dp(size.posterHeight)))
            addView(title)
        }
        posters += poster
        val holder = Holder(card, frame, poster, placeholder, title, watched, remaining, progressBar)
        fun current() = holder.bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }?.let(::getItem)
        card.highlightOnFocus(frame) { focused ->
            title.setTextColor(if (focused) COLOR_TEXT else COLOR_MUTED)
            if (focused) current()?.let(onFocused)
        }
        card.setOnClickListener { current()?.let { onClick(it.movie) } }
        if (onLongClick != null) {
            card.setOnLongClickListener { current()?.let { onLongClick.invoke(it.movie) }; true }
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val (movie, progress) = getItem(position)
        val context = holder.card.context
        holder.frame.background = context.rounded(placeholderColors(movie.title), CARD_RADIUS)
        holder.card.contentDescription = listOf(movie.title, movie.genre).filter { it.isNotEmpty() }.joinToString(", ")
        holder.title.text = movie.title
        holder.placeholder.text = movie.title
        holder.progressBar.visibility = if (progress == null) View.GONE else View.VISIBLE
        val done = (progress ?: 0f).coerceIn(0f, 1f)
        holder.watched.layoutParams = LinearLayout.LayoutParams(0, -1, done)
        holder.remaining.layoutParams = LinearLayout.LayoutParams(0, -1, 1f - done)
        Posters.show(holder.poster, movie, context.dp(size.width))
    }

    /** Semua gambar kartu yang pernah dibuat, termasuk yang sedang disimpan RecyclerView. */
    private val posters = mutableListOf<ImageView>()

    fun releasePosters() = posters.forEach(Posters::clear)

    /** Payload menjaga kartu, dan fokus remote di atasnya, tetap sama. */
    fun restorePosters() = notifyItemRangeChanged(0, itemCount, Unit)

    private object Diff : DiffUtil.ItemCallback<MovieCard>() {
        override fun areItemsTheSame(a: MovieCard, b: MovieCard) = a.movie.streamUrl == b.movie.streamUrl
        override fun areContentsTheSame(a: MovieCard, b: MovieCard) = a == b
        // Payload mencegah pertukaran ViewHolder yang membuat fokus remote hilang.
        override fun getChangePayload(a: MovieCard, b: MovieCard): Any = Unit
    }

    companion object {
        const val CARD_RADIUS = 12
    }
}
