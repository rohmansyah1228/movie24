package id.tubapustaka.tubamovietv

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Daftar sumber yang disimpan lokal di perangkat. */
class SourceStore(context: Context) {
    private val prefs = context.getSharedPreferences("tuba_movie_tv", Context.MODE_PRIVATE)
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun all(): List<Source> {
        migrateSingleSource()
        val array = JSONArray(prefs.getString("sources", "[]"))
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val source = Source(
                id = item.getString("id"),
                name = item.getString("name"),
                url = item.getString("url"),
                type = SourceType.valueOf(item.getString("type")),
                imageUrl = httpsUrlOrNull(item.optString("image"))
            )
            // Versi 0.7.0 menyimpan halaman film sebagai WEB bergambar.
            if (source.type == SourceType.WEB && source.imageUrl != null) {
                if (isFrontPage(source.url)) source.copy(name = hostOf(source.url), imageUrl = null) else source.copy(type = SourceType.PAGE)
            } else source
        }
    }

    /** [action] dipanggil setiap kali daftar sumber berubah; null menghentikannya. */
    fun onChange(action: (() -> Unit)?) {
        listener?.let(prefs::unregisterOnSharedPreferenceChangeListener)
        // Disimpan di sini karena SharedPreferences hanya memegang referensi lemah.
        listener = action?.let { SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> it() } }
        listener?.let(prefs::registerOnSharedPreferenceChangeListener)
    }

    /** Menambah sumber baru, atau mengganti sumber dengan id yang sama. */
    fun save(source: Source) {
        val current = all()
        write(
            if (current.any { it.id == source.id }) current.map { if (it.id == source.id) source else it }
            else current + source
        )
    }

    fun delete(id: String) = write(all().filterNot { it.id == id })

    private fun write(sources: List<Source>) {
        val array = JSONArray()
        sources.forEach {
            array.put(
                JSONObject().put("id", it.id).put("name", it.name).put("url", it.url)
                    .put("type", it.type.name).put("image", it.imageUrl)
            )
        }
        prefs.edit().putString("sources", array.toString()).apply()
    }

    /** Tahap 3 hanya menyimpan satu sumber; pindahkan ke format daftar. */
    private fun migrateSingleSource() {
        if (prefs.contains("sources")) return
        val url = prefs.getString("source_url", null) ?: return
        val name = prefs.getString("source_name", null) ?: "Sumber streaming"
        write(listOf(Source(newId(), name, url, SourceType.WEB)))
        prefs.edit().remove("source_url").remove("source_name").apply()
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}
