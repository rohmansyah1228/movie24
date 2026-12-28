package id.tubapustaka.tubamovietv

import android.content.Context
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.widget.ImageView

/**
 * Memenuhi bingkai seperti CENTER_CROP. Dengan [keepWhole], gambar yang akan terpotong banyak
 * ditampilkan utuh; tanpa itu poster tegak dipotong di bagian bawah agar wajah tetap terlihat.
 */
class PosterView(context: Context, private val keepWhole: Boolean = false) : ImageView(context) {
    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        place()
    }

    override fun setImageResource(resId: Int) {
        super.setImageResource(resId)
        place()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        place()
    }

    private fun place() {
        val picture = drawable ?: return
        val w = picture.intrinsicWidth.toFloat()
        val h = picture.intrinsicHeight.toFloat()
        if (w <= 0 || h <= 0 || width == 0 || height == 0) return
        val fill = maxOf(width / w, height / h)
        val fit = minOf(width / w, height / h)
        val scale = if (keepWhole && fit < fill * MIN_VISIBLE) fit else fill
        imageMatrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((width - w * scale) / 2, (height - h * scale) * if (h > w) 0.15f else 0.5f)
        }
    }

    private companion object {
        /** Bagian gambar yang minimal harus terlihat bila dipotong. */
        const val MIN_VISIBLE = 0.65f
    }
}
