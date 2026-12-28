package id.tubapustaka.tubamovietv

import android.content.Context
import android.graphics.Rect
import android.view.ViewGroup
import android.widget.ScrollView

/** Menggulir per baris: baris terfokus tampil utuh dan tidak ada judul baris yang terpotong di atas. */
class RowScroller(context: Context) : ScrollView(context) {
    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int {
        val page = getChildAt(0) as? ViewGroup ?: return 0
        val rows = (0 until page.childCount).map(page::getChildAt).filter { it.visibility != GONE && it.height > 0 }
        val focused = rows.firstOrNull { rect.centerY() in it.top until it.bottom } ?: return 0
        val first = rows.first { it === focused || focused.bottom - it.top <= height }
        val end = (page.height - height).coerceAtLeast(0)
        return first.top.coerceAtMost(end) - scrollY
    }

    // Baris di atasnya bisa berubah tinggi saat katalog selesai dimuat.
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val focused = findFocus() ?: return
        if (focused === this) return
        val rect = Rect(0, 0, focused.width, focused.height)
        offsetDescendantRectToMyCoords(focused, rect)
        scrollBy(0, computeScrollDeltaToGetChildRectOnScreen(rect))
    }
}
