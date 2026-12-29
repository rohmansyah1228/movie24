package id.tubapustaka.tubamovietv

import org.json.JSONException
import org.json.JSONObject
import java.net.URI

data class Movie(
    val title: String,
    val genre: String,
    val description: String,
    val streamUrl: String,
    val posterUrl: String? = null,
    /** Poster tegak (panjang ke bawah). */
    val tall: Boolean = false,
    /** [streamUrl] adalah halaman situs, bukan berkas video; gambarnya diminta seperti dari halaman itu. */
    val webPage: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("title", title)
        .put("genre", genre)
        .put("description", description)
        .put("stream", streamUrl)
        .put("poster", posterUrl)
        .put("tall", tall)

    companion object {
        /** Mengembalikan null bila judul kosong atau alamat stream bukan HTTPS. */
        fun fromJson(json: JSONObject): Movie? {
            val title = json.text("title")
            val stream = httpsUrlOrNull(json.text("stream")) ?: return null
            if (title.isEmpty()) return null
            return Movie(
                title = title,
                genre = json.text("genre"),
                description = json.text("description"),
                streamUrl = stream,
                posterUrl = httpsUrlOrNull(json.text("poster")),
                tall = json.optBoolean("tall")
            )
        }

        /** optString mengubah null JSON menjadi teks "null"; di sini null dianggap kosong. */
        private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key).trim()

        fun fromJsonString(text: String?): Movie? = try {
            text?.let { fromJson(JSONObject(it)) }
        } catch (_: JSONException) {
            null
        }
    }
}

/** WEB: halaman depan situs. CATALOG: berkas JSON. PAGE: satu halaman film yang disimpan dari browser. */
enum class SourceType { WEB, CATALOG, PAGE }

/** [imageUrl] hanya dipakai jenis PAGE. */
data class Source(
    val id: String,
    val name: String,
    val url: String,
    val type: SourceType,
    val imageUrl: String? = null
)

/** Tanda yang diterima browser di alamat, tetapi ditolak java.net.URI. */
private val UNSAFE_IN_URL = Regex("""[ |{}^`"<>\\]|%(?![0-9A-Fa-f]{2})""")

/** Mengembalikan alamat bila berupa HTTPS dengan host yang valid; selain itu null. Tanda khusus diubah, misalnya spasi menjadi %20. */
fun httpsUrlOrNull(value: String): String? {
    val text = value.trim().replace(UNSAFE_IN_URL) { "%%%02X".format(it.value[0].code) }
    val uri = try { URI(text) } catch (_: Exception) { return null }
    return text.takeIf { uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() }
}

/** Untuk ketikan pengguna: menambahkan https:// hanya bila skema memang tidak ditulis. */
fun typedUrlOrNull(value: String): String? {
    val text = value.trim()
    return httpsUrlOrNull(if ("://" in text) text else "https://$text")
}
