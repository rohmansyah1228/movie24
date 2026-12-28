# Movie 24

Aplikasi menonton untuk Android TV dan HP (Android 10 ke atas), dibuat dengan Kotlin.

## Fitur
- **Film dari situs di beranda.** Tambahkan situs streaming di Kelola sumber; judul dan poster di halaman depannya tampil sebagai baris film. Menekan film membuka halamannya di situs itu.
- **Browser untuk remote.** Tombol arah berpindah antar tautan dan tombol, tanpa kursor. Halaman bisa disimpan ke beranda.
- **Film gratis bawaan:** Sintel, Tears of Steel, dan Big Buck Bunny.
- **Katalog sendiri** berupa berkas JSON; lihat `contoh-katalog.json`.
- **Lanjutkan menonton** dan **pembaruan aplikasi** dari repositori ini.

Movie 24 tidak menyediakan film dan tidak membuka konten berbayar. Yang bisa ditonton mengikuti aturan tiap situs. Video dengan DRM belum didukung.

## Memasang
Buka cabang [`rilis`](https://github.com/rohmansyah1228/movie24/tree/rilis), unduh APK dengan versi terbaru, lalu buka di perangkat. Versi berikutnya bisa diunduh lewat Pengaturan → Periksa pembaruan.

## Membangun sendiri
Perlu JDK 17 dan Android SDK 36.

```
./gradlew assembleRelease testDebugUnitTest
```

APK buatan sendiri memakai kunci tanda tangan yang berbeda, jadi tidak bisa menimpa APK dari cabang `rilis`.

## Merilis versi baru
1. Naikkan `versionCode` dan `versionName` di `app/build.gradle.kts`.
2. Jalankan `alat/rilis.sh <folder cabang rilis> "catatan singkat"`. APK dan `versi.txt` ditulis ke folder itu.
3. Unggah cabang `rilis`. Aplikasi membaca `versi.txt` di sana, jadi halaman Releases tidak dipakai. Jangan pernah mengunggah kuncinya.

Catatan teknis per tahap ada di [docs/riwayat.md](docs/riwayat.md).

## Kredit
Sintel, Tears of Steel, dan Big Buck Bunny © Blender Foundation, Creative Commons Attribution; poster diambil dari film tersebut dan dipotong. Font Plus Jakarta Sans: SIL Open Font License (`licenses/PlusJakartaSans-OFL.txt`).
