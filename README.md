# Movie 24

Aplikasi menonton untuk Android TV dan HP (Android 10 ke atas), dibuat dengan Kotlin.

## Fitur
- **Film dari situs di beranda.** Tambahkan situs streaming di Kelola sumber; judul dan poster di halaman depannya tampil sebagai baris film. Menekan film membuka halamannya di situs itu.
- **Browser untuk remote.** Tombol arah berpindah antar tautan dan tombol, tanpa kursor. Halaman bisa disimpan ke beranda.
- **Film gratis bawaan:** Sintel, Tears of Steel, dan Big Buck Bunny.
- **Katalog sendiri** berupa berkas JSON; lihat `contoh-katalog.json`.
- **Lanjutkan menonton** dan **pembaruan aplikasi** dari halaman Releases.

Movie 24 tidak menyediakan film dan tidak membuka konten berbayar. Yang bisa ditonton mengikuti aturan tiap situs. Video dengan DRM belum didukung.

## Memasang
Unduh APK dari [Releases](https://github.com/rohmansyah1228/movie24/releases), lalu buka di perangkat. Versi berikutnya bisa dipasang lewat Pengaturan → Periksa pembaruan.

## Membangun sendiri
Perlu JDK 17 dan Android SDK 36.

```
./gradlew assembleDebug testDebugUnitTest
```

APK buatan sendiri memakai kunci tanda tangan yang berbeda, jadi tidak bisa menimpa APK dari Releases.

## Merilis versi baru
1. Naikkan `versionCode` dan `versionName` di `app/build.gradle.kts`.
2. Bangun APK dengan kunci yang sama seperti rilis sebelumnya. Jangan pernah mengunggah kuncinya.
3. Buat Release dengan tag sama seperti `versionName`, misalnya `v0.11.0`, dan lampirkan APK.

Catatan teknis per tahap ada di [docs/riwayat.md](docs/riwayat.md).

## Kredit
Sintel, Tears of Steel, dan Big Buck Bunny © Blender Foundation, Creative Commons Attribution; poster diambil dari film tersebut dan dipotong. Font Plus Jakarta Sans: SIL Open Font License (`licenses/PlusJakartaSans-OFL.txt`).
