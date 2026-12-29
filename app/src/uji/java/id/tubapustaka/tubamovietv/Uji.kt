package id.tubapustaka.tubamovietv

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.webkit.WebResourceResponse
import android.widget.LinearLayout
import java.io.ByteArrayInputStream
import java.io.IOException

/** Dipasang di Application, supaya tetap ada bila Android membuka lagi browser setelah prosesnya mati. */
class UjiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        testPages = { TestPages.answer(this, it) }
    }
}

/** Melayani halaman uji dari dalam APK. Dua alamat, karena pemutar di situs film juga beda alamat dari halamannya. */
object TestPages {
    const val START = "https://uji.movie24.test/uji.html"
    private val HOSTS = setOf("uji.movie24.test", "pemutar.movie24.test")

    fun answer(context: Context, uri: Uri): WebResourceResponse? {
        if (uri.host !in HOSTS) return null
        val name = uri.lastPathSegment.orEmpty()
        val type = if (name.endsWith(".webm")) "video/webm" else "text/html"
        val headers = mapOf("Cache-Control" to "no-store")
        return try {
            WebResourceResponse(type, "utf-8", 200, "OK", headers, context.assets.open("uji/$name"))
        } catch (_: IOException) {
            WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers, ByteArrayInputStream(ByteArray(0)))
        }
    }
}

class UjiActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        val start = tvButton("Mulai uji remote", R.drawable.ic_film) {
            startActivity(Intent(this, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, TestPages.START))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(COLOR_BG)
            setPadding(dp(60), 0, dp(60), 0)
            addView(label("Movie 24 Uji", 34f, weight = EXTRABOLD))
            addView(
                label(
                    "Aplikasi percobaan versi ${packageManager.getPackageInfo(packageName, 0).versionName}. " +
                        "Movie 24 yang biasa dan datanya tidak berubah.\n\n" +
                        "Uji remote memakai video di dalam aplikasi, jadi tidak perlu internet. Ikuti petunjuk di atas video.",
                    18f, COLOR_MUTED
                ).apply { setLineSpacing(0f, 1.3f) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) }
            )
            addView(LinearLayout(context).apply {
                addView(start, LinearLayout.LayoutParams(-2, dp(48)))
                addView(tvButton("Buka beranda Movie 24", R.drawable.ic_globe) {
                    startActivity(Intent(this@UjiActivity, MainActivity::class.java))
                }, LinearLayout.LayoutParams(-2, dp(48)).apply { marginStart = dp(14) })
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(30) })
        })
        start.requestFocus()
    }
}
