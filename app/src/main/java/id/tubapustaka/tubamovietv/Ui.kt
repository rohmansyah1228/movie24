package id.tubapustaka.tubamovietv

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

val COLOR_BG = Color.rgb(16, 14, 23)
val COLOR_SURFACE = Color.rgb(40, 35, 54)
val COLOR_TEXT = Color.rgb(246, 241, 231)
val COLOR_MUTED = Color.rgb(176, 168, 189)
val COLOR_ACCENT = Color.rgb(255, 181, 46)
val COLOR_ON_ACCENT = Color.rgb(26, 18, 6)

const val NORMAL = 400
const val SEMIBOLD = 600
const val EXTRABOLD = 800

/** Menyembunyikan bilah status dan navigasi HP; di TV keduanya memang tidak ada. */
fun Activity.hideSystemBars() {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowInsetsControllerCompat(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** Menjauhkan isi dari lubang kamera dan keyboard. */
fun View.avoidCutoutAndKeyboard() = ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
    val space = insets.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
    view.setPadding(space.left, space.top, space.right, space.bottom)
    insets
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Context.rounded(colors: IntArray, radius: Int): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = dp(radius).toFloat() }

fun Context.rounded(color: Int, radius: Int) = rounded(intArrayOf(color, color), radius)

fun Context.label(value: String, size: Float, color: Int = COLOR_TEXT, weight: Int = NORMAL) = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(color)
    typeface = Typeface.create(resources.getFont(R.font.jakarta), weight, false)
    includeFontPadding = false
}

/** Tombol teks yang fokusnya jelas terlihat dari jarak menonton TV. */
fun Context.tvButton(label: String, icon: Int = 0, onClick: () -> Unit): TextView =
    label(label, 14f, COLOR_TEXT, SEMIBOLD).apply {
        fun paint(focused: Boolean) {
            background = rounded(if (focused) COLOR_ACCENT else COLOR_SURFACE, 24)
            val color = if (focused) COLOR_ON_ACCENT else COLOR_TEXT
            setTextColor(color)
            compoundDrawableTintList = ColorStateList.valueOf(color)
        }
        setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        compoundDrawablePadding = if (icon == 0) 0 else dp(8)
        gravity = Gravity.CENTER
        isFocusable = true
        isSingleLine = true
        setPadding(dp(18), 0, dp(18), 0)
        paint(false)
        setOnFocusChangeListener { _, focused -> paint(focused) }
        setOnClickListener { onClick() }
    }

/** Ubin situs, dipakai di beranda dan di layar awal browser. */
fun Context.siteTile(name: String, icon: Int, onFocused: () -> Unit = {}, onClick: () -> Unit): TextView =
    label(name, 16f, weight = SEMIBOLD).apply {
        setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        compoundDrawablePadding = dp(12)
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        background = rounded(COLOR_SURFACE, MovieAdapter.CARD_RADIUS)
        setPadding(dp(18), 0, dp(14), 0)
        isFocusable = true
        defaultFocusHighlightEnabled = false
        highlightOnFocus(this) { if (it) onFocused() }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(CardSize.WIDE.width), dp(68)).apply { marginEnd = dp(16) }
    }

/** Kolom teks dengan bingkai saat terfokus. */
fun EditText.styleAsTvField() {
    val box = context.rounded(COLOR_SURFACE, 12)
    background = box
    textSize = 15f
    typeface = Typeface.create(resources.getFont(R.font.jakarta), NORMAL, false)
    setTextColor(COLOR_TEXT)
    setHintTextColor(COLOR_MUTED)
    setPadding(context.dp(16), 0, context.dp(16), 0)
    setOnFocusChangeListener { _, focused ->
        box.setStroke(if (focused) context.dp(3) else 0, COLOR_ACCENT)
    }
}

private val PLACEHOLDERS = arrayOf(
    intArrayOf(0xFF5B3A6B.toInt(), 0xFF2A1D3D.toInt()),
    intArrayOf(0xFF7A3B3F.toInt(), 0xFF35192A.toInt()),
    intArrayOf(0xFF2F5D62.toInt(), 0xFF16293A.toInt()),
    intArrayOf(0xFF7B5A2E.toInt(), 0xFF33222A.toInt()),
    intArrayOf(0xFF3D4C86.toInt(), 0xFF1C1E40.toInt())
)

/** Warna tetap per judul, dipakai saat poster tidak ada atau belum termuat. */
fun placeholderColors(title: String): IntArray = PLACEHOLDERS[Math.floorMod(title.hashCode(), PLACEHOLDERS.size)]
