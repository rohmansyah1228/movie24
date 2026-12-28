package id.tubapustaka.tubamovietv

/** Film pendek Blender Foundation berlisensi Creative Commons Attribution, dengan poster di dalam aplikasi. */
object FreeMovies {
    private const val SHAKA = "https://storage.googleapis.com/shaka-demo-assets"

    private val posters = linkedMapOf(
        Movie(
            "Sintel", "Animasi fantasi • 15 menit",
            "Seorang gadis menjelajahi negeri bersalju untuk mencari naga kecil yang pernah ia rawat. © Blender Foundation, CC BY.",
            "$SHAKA/sintel/dash.mpd"
        ) to R.drawable.poster_sintel,
        Movie(
            "Tears of Steel", "Fiksi ilmiah • 12 menit",
            "Sekelompok prajurit dan ilmuwan berkumpul di Amsterdam untuk menyelamatkan dunia dari robot. © Blender Foundation, CC BY.",
            "$SHAKA/tos/dash.mpd"
        ) to R.drawable.poster_tears,
        Movie(
            "Big Buck Bunny", "Animasi komedi • 10 menit",
            "Kelinci raksasa yang baik hati membalas tiga pengganggu di hutan. © Blender Foundation, CC BY.",
            "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"
        ) to R.drawable.poster_bunny
    )

    val all: List<Movie> = posters.keys.toList()

    fun posterOf(movie: Movie): Int? = posters.entries.firstOrNull { it.key.streamUrl == movie.streamUrl }?.value
}
