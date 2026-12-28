package id.tubapustaka.tubamovietv

import org.json.JSONObject
import org.json.JSONTokener

/** Judul dan gambar sampul yang disediakan halaman web, untuk kartu di beranda. */
data class SavedPage(val title: String, val imageUrl: String?, val stale: Boolean = false, val shownUrl: String? = null) {
    companion object {
        /**
         * Situs yang berpindah halaman tanpa memuat ulang sering menyisakan sampul halaman pertama.
         * Dalam keadaan itu dipakai judul tab dan gambar terbesar yang sedang tampak.
         */
        const val SCRIPT = """(() => {
            const meta = n => document.querySelector('meta[property="' + n + '"],meta[name="' + n + '"]')?.content || '';
            const first = performance.getEntriesByType('navigation')[0]?.name || location.href;
            const plain = t => t.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '');
            const name = plain(meta('og:title'));
            const fresh = first.split('#')[0] === location.href.split('#')[0] || (name && plain(document.title).includes(name));
            const shown = [...document.images].map(i => [i, i.getBoundingClientRect()])
                .filter(([i, r]) => /^https?:/.test(i.currentSrc) && i.naturalWidth >= 200 && r.width > 80 && r.bottom > 0 && r.top < innerHeight)
                .sort((a, b) => b[1].width * b[1].height - a[1].width * a[1].height)[0];
            const poster = document.querySelector('video[poster]')?.poster || '';
            const https = image => {
                try { return image ? new URL(image, location.href).href.replace(/^http:/, 'https:') : ''; } catch (_) { return ''; }
            };
            return { title: (fresh && meta('og:title')) || document.title, stale: !fresh,
                image: https(fresh && meta('og:image')), shown: https(poster || (shown ? shown[0].currentSrc : '')) };
        })()"""

        /** [json] berasal dari halaman web, jadi isinya tidak dipercaya begitu saja. */
        fun parse(json: String?, url: String): SavedPage {
            val data = runCatching { JSONTokener(json.orEmpty()).nextValue() as? JSONObject }.getOrNull()
            val title = data?.optString("title").orEmpty().replace(Regex("\\s+"), " ").trim().take(120)
            return SavedPage(
                withoutSiteName(title, url).ifEmpty { hostOf(url) },
                image(data, "image"),
                data?.optBoolean("stale") == true,
                image(data, "shown")
            )
        }

        private fun image(data: JSONObject?, key: String) =
            data?.optString(key)?.replace("&amp;", "&")?.takeIf { it.length < 2_000 }?.let(::httpsUrlOrNull)

        /** Gambar yang juga dipakai halaman depan situs adalah logo, bukan sampul film. */
        fun pickImage(cover: String?, siteLogo: String?, card: String?, shown: String?): String? =
            cover?.takeIf { it.substringBefore('?') != siteLogo?.substringBefore('?') } ?: card ?: shown

        /** wetv.vip/id/play/x menjadi wetv.vip/id bila bagian pertamanya kode bahasa. */
        fun frontPageOf(url: String): String {
            val uri = java.net.URI(url)
            val first = uri.path.orEmpty().split('/').firstOrNull { it.isNotEmpty() }.orEmpty()
            return "https://${uri.host}/" + if (first.length == 2) first else ""
        }

        /** Sampul menurut HTML halaman itu sendiri, dipakai bila data di browser masih milik halaman sebelumnya. */
        fun imageFromHtml(html: String): String? = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }
            .firstOrNull { Regex("""(property|name)\s*=\s*["']og:image["']""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            ?.let { Regex("""content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
            ?.replace("&amp;", "&")?.replace(Regex("^http:"), "https:")?.let(::httpsUrlOrNull)

        /** "Judul | WeTV" di wetv.vip menjadi "Judul". */
        private fun withoutSiteName(title: String, url: String): String {
            val cut = Regex("\\s[|:–—-]\\s").findAll(title).lastOrNull() ?: return title
            val suffix = title.substring(cut.range.last + 1).lowercase().filter(Char::isLetterOrDigit)
            val isSite = hostOf(url).split('.').any { it.length >= 4 && it in suffix }
            return if (isSite) title.substring(0, cut.range.first).trim() else title
        }
    }
}

fun hostOf(url: String): String = runCatching { java.net.URI(url).host }.getOrNull().orEmpty().removePrefix("www.")

private val LIST_PAGES = setOf(
    "home", "beranda", "film", "films", "movie", "movies", "series", "drama", "tv", "video", "videos", "browse", "explore"
)

/**
 * Halaman depan situs, misalnya wetv.vip/id atau studio.blender.org/films/. Banyak situs menaruh
 * filmnya langsung di a.com/judul-film, jadi satu tingkat saja belum berarti halaman depan.
 */
fun isFrontPage(url: String): Boolean {
    val parts = runCatching { java.net.URI(url).path }.getOrNull().orEmpty().lowercase().split('/').filter { it.isNotEmpty() }
    return parts.isEmpty() || parts.size == 1 && (parts[0] in LIST_PAGES || Regex("[a-z]{2}([-_][a-z]{2})?").matches(parts[0]))
}
