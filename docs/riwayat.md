# Riwayat pengerjaan Movie 24

Catatan per tahap; bagian awal menggambarkan keadaan saat itu dan sebagian sudah berubah.

Nama lama: Tuba Movie TV. Nama tampilan ada di `app/src/main/res/values/strings.xml`; logo di `drawable/logo.xml`, ikon di `drawable/ic_launcher_foreground.xml`, banner di `drawable-xxxhdpi/tv_banner.png`. ID paket tetap `id.tubapustaka.tubamovietv` supaya pembaruan tidak menghapus data.

Starter project Android TV native untuk Android 10–12 (minSdk 29).

## Isi tahap pertama
- Beranda gelap bergaya layanan streaming.
- Kartu film demo yang dapat dipilih dengan D-pad / tombol OK.
- Fokus kartu terlihat dan membesar saat dipilih.
- Pemutar video fullscreen memakai AndroidX Media3 ExoPlayer.
- Sampel video HTTPS untuk menguji alur aplikasi.

## Membuka project
1. Ekstrak ZIP.
2. Buka Android Studio.
3. Pilih **Open** lalu pilih folder `TubaMovieTV`.
4. Gunakan JDK 17 saat diminta.
5. Tunggu Gradle Sync.
6. Jalankan pada Android TV atau emulator Android TV API 29+.

## Mengganti sumber video
Tambahkan katalog JSON lewat Kelola sumber (lihat Tahap 4). Alamat `stream` harus berupa URL HTTPS langsung ke media yang Anda berhak putar, misalnya MP4 atau HLS `.m3u8`. Untuk layanan streaming pihak ketiga, gunakan API / SDK resmi dan URL playback yang diberikan secara sah; jangan memasukkan halaman web yang berisi iklan ke pemutar.

## Catatan
- Ini fondasi UI dan playback demo, belum merupakan aplikasi produksi.
- Belum ada pencarian, favorit, DRM, subtitle eksternal, atau integrasi penyedia streaming.
- Tidak ada pemblokir iklan umum. Aplikasi hanya menerima URL media langsung; popup/redirect dari halaman web tidak dijalankan karena tidak menggunakan browser tertanam.
- Untuk menguji build, diperlukan Android Studio dan koneksi internet untuk mengunduh dependensi Gradle.


## Tahap 2 — Browser TV aman
- Tombol Browser Streaming ditambahkan di beranda.
- Browser menerima alamat HTTPS.
- Tombol remote OK untuk membuka alamat; tombol Back kembali ke halaman sebelumnya.
- Popup / jendela baru diblokir.
- Safe Browsing diaktifkan.
- Skema non-HTTPS (misalnya intent:// atau javascript:) ditolak saat navigasi utama.
- JavaScript dan DOM storage diaktifkan agar situs streaming modern yang sah dapat berfungsi.

Batasan keamanan:
- Ini bukan pemblokir iklan universal dan tidak menghapus iklan dari situs.
- Tidak mengakali paywall, DRM, proteksi, atau mekanisme iklan.
- Jangan masukkan situs yang tidak dipercaya, kata sandi, atau data pribadi.
- Browser ini masih prototipe; untuk rilis perlu kebijakan domain, penanganan download, izin, dan pengujian keamanan lebih lanjut.


## Tahap 3 — Pengaturan sumber
- Menu Kelola sumber di beranda.
- Menyimpan satu alamat HTTPS (digantikan daftar sumber di Tahap 4) dan nama sumber menggunakan SharedPreferences.
- Tombol membuka alamat yang tersimpan di Browser TV.
- Validasi skema HTTPS dan host sebelum menyimpan.
- Data hanya tersimpan lokal di perangkat.


## Tahap 4 — Multi-sumber, katalog, dan lanjutkan menonton
- Kelola sumber menyimpan banyak sumber: tambah, ubah, hapus. Sumber dari Tahap 3 dipindahkan otomatis.
- Dua jenis sumber: **Halaman web** (dibuka di Browser TV) dan **Katalog JSON** (tampil sebagai baris film di beranda).
- Poster dari katalog diunduh dan disimpan sementara di memori.
- Baris "Lanjutkan menonton": posisi terakhir disimpan lokal, maksimal 20 film. Tahan OK untuk menghapus.
- Pemutar melanjutkan video setelah kembali dari Home, dan menampilkan pesan bila gagal.

Format katalog (lihat `contoh-katalog.json`): `title` dan `stream` wajib; `genre`, `description`, dan `poster` opsional. Semua alamat harus HTTPS. Item yang tidak valid dilewati. Ukuran maksimal 4 MB.

Build dan tes dari terminal: `./gradlew assembleDebug testDebugUnitTest`

Belum termasuk pencarian, favorit, sinkronisasi cloud, atau pengelolaan akun penyedia streaming.


## Tahap 5 — Browser dengan remote
- Tombol arah berpindah antar-tautan, tombol, kolom, dan video dengan bingkai oranye; OK menekan. Tidak memakai kursor.
- Berfungsi juga di dalam iframe bila WebView perangkat mendukung skrip awal dokumen.
- OK pada video memutarnya layar penuh. Saat layar penuh: OK jeda/putar, kiri/kanan mundur/maju 10 detik, Back keluar.
- Keyboard baru muncul setelah OK ditekan pada kolom teks.
- Jendela baru diblokir; tautan "jendela baru" ke situs yang sama dibuka di halaman yang sama.
- Skrip navigasi ada di `app/src/main/res/raw/tv_nav.js`.
- Elemen yang menempel di layar (tombol chat, header) hanya disinggahi sekali saat naik/turun supaya fokus tidak terjebak.
- Mendukung situs berbasis komponen web (shadow DOM terbuka), dan melanjutkan dari posisi terakhir bila situs menggambar ulang elemen yang terfokus.
- Fokus hanya berpindah ke elemen yang benar-benar tampak; menu tersembunyi dan isi di balik lapisan persetujuan dilewati.
- Penggeser (slider): OK, geser dengan tombol arah, lalu OK lagi untuk selesai.
- Tautan `http://` otomatis dicoba lewat HTTPS.


## Tahap 6 — Tampilan baru
- Beranda menampilkan gambar besar, judul, dan ringkasan film yang sedang dipilih.
- Baris: Lanjutkan menonton, katalog Anda, Film gratis, dan Situs.
- Bilah alamat browser tersembunyi selama halaman ditelusuri; tekan Atas di puncak halaman untuk memunculkannya.
- Pemutar menampilkan judul film dan tombol subtitle.

Kredit: Sintel, Tears of Steel, dan Big Buck Bunny © Blender Foundation, lisensi Creative Commons Attribution. Gambar poster diambil dari film tersebut dan dipotong. Font Plus Jakarta Sans memakai SIL Open Font License (`licenses/PlusJakartaSans-OFL.txt`).


## Tahap 7 — Simpan halaman dari situs
- Tombol **Simpan** di browser menaruh halaman yang sedang dibuka di beranda, lengkap dengan judul dan sampul yang disediakan situsnya. Kartunya membuka kembali halaman itu di browser. Tahan OK (atau tahan jari) pada kartu untuk menghapus.
- Tahan tombol Back di browser untuk memunculkan kolom alamat dan tombol Simpan.
- Dapat dipakai di HP: layar penuh, bilah alamat selalu tampak, dan ringkasan film terisi tanpa remote.


## Tahap 8 — Film dari situs di beranda
- Situs yang ditambahkan di Kelola sumber dibaca halaman depannya, lalu judul dan posternya tampil sebagai baris film. Menekan film membuka halamannya di situs; videonya tidak diambil aplikasi.
- Pembacaan memakai WebView tersembunyi (`SiteFilms.kt`, `res/raw/site_films.js`), satu situs setiap kali, dan diulang bila daftarnya lebih lama dari 3 jam.
- Situs yang tidak memakai tautan biasa untuk filmnya, atau meminta login lebih dulu, tidak terbaca; barisnya menampilkan tombol Buka situs.
- Bilah browser tersembunyi. Di HP, tombol titik tiga di kanan bawah memunculkannya; di TV, tahan Back.

### Perbaikan 0.8.1
Pemeriksaan bug atas Tahap 8. Setiap bug punya tes di `BugHuntTest.kt`.

## Tahap 9 — Poster tegak dan pilihan situs di browser
- Film dari situs dengan gambar panjang ke bawah dikumpulkan di satu baris dengan kartu tegak; gambar lebar di baris "Lainnya". Di baris lain, gambar tegak ditampilkan utuh, tidak dipotong.
- Layar awal browser menampilkan situs dan film tersimpan sebagai pilihan, ditambah tombol Kelola sumber.

## Tahap 10 — Pengaturan dan pembaruan
- Tombol Pengaturan di kanan atas beranda: Kelola sumber, Perbarui daftar film, dan Periksa pembaruan.
- Pembaruan aplikasi dibaca dari Releases repositori GitHub **publik** `rohmansyah1228/movie24`; alamatnya bisa diganti di Pengaturan. Cara merilis: naikkan `versionCode` dan `versionName`, bangun APK, lalu buat Release dengan tag yang sama dengan `versionName` (misalnya `v0.11.0`) dan lampirkan berkas `.apk`.
- Semua APK harus ditandatangani dengan kunci yang sama. Simpan cadangan kuncinya dan jangan unggah ke repositori.


## Tahap 11 — Penanda pilihan dan pembaruan tanpa izin khusus
- Penanda pilihan di halaman web hanya muncul saat remote dipakai: garis putih membulat dengan bayangan. Dengan sentuhan, dan pada video layar penuh, tidak ada penanda.
- Pembaruan diunduh oleh Android ke folder Download dan dipasang oleh pengguna, jadi izin memasang aplikasi dihapus.
- Pembaruan dibaca dari `versi.txt` di cabang `rilis`, bukan lagi dari Releases (menggantikan keterangan Tahap 10). SHA-256 APK dicocokkan setelah diunduh.
- APK dirakit sebagai versi rilis, bukan debug, dan ditandatangani dengan kunci sendiri `CN=Movie 24`. Silsilah kunci (APK Signature Scheme v3) membuat versi lama berkunci debug tetap bisa diperbarui tanpa kehilangan data.

### 0.11.1 — perbaikan bug
- Sentuhan: Enter/Cari dari papan ketik HP di kolom pencarian situs tidak lagi ditelan.
- Tautan `target=_blank` (juga lewat `<base target>`) ke situs yang sama dibuka di halaman ini, dengan sentuhan maupun remote. Target yang menunjuk iframe, misalnya pilihan server, tetap membuka di iframe itu.
- Penanda remote: selalu tampak di banner besar, di kartu yang bayangannya terpotong (garis biru), dan setelah keluar dari layar penuh.
- Pembaruan: status unduhan ditanyakan ke Android, jadi unduhan yang dibatalkan bisa diulang dan keluar dari Pengaturan tidak membuat unduhan dobel.

### 0.11.2
- Ubin Kelola sumber dihapus dari layar awal browser; menunya tetap ada di beranda dan Pengaturan.

### 0.11.3
- Penanda remote kembali berupa bingkai kuning, digambar di lapisan tersendiri di atas halaman (popover bila tersedia). Sebelumnya poster yang diposisikan khusus menutupi garis penanda, jadi pilihan tidak terlihat di TV. Dengan sentuhan dan pada video layar penuh tetap tanpa bingkai.

### 0.11.4 — perbaikan bug
- Remote tetap bekerja setelah situs menulis ulang halaman atau iframe pemutarnya dengan `document.write`.
- Tautan jendela baru ke subdomain, alamat tanpa `www`, atau `http` di situs yang sama dibuka di halaman ini; situs lain tetap ditolak.
- Bingkai kuning: tampak di pemutar layar penuh dan dialog pada WebView tanpa popover, tepat letaknya di situs ber-CSS zoom, dan muncul di banner tautan yang berisi video.
- Wadah besar yang dipilih tidak lagi ditelusuri ulang setiap 200 ms.

### 0.11.5
- Poster film dari situs diminta dengan identitas browser dan alamat depan situsnya (Referer), karena sebagian situs menolak permintaan tanpa keduanya. Situs dengan pemeriksaan anti-bot (captcha) tetap bisa tanpa gambar.
- Bila mesin halaman web mati di tengah tontonan, halamannya dibuka lagi. Bila mati lagi dalam satu menit, browser ditutup.
- Layar dijaga menyala selama halaman memutar video, juga bila videonya tidak layar penuh.
- Gambar beranda dilepas dari memori sebelum browser dibuka. Pengaturan menampilkan kapan dan mengapa aplikasi terakhir berhenti sendiri.

### 0.11.6 — hemat memori
- Beranda melepas semua gambarnya selama browser dibuka dan memuatnya lagi saat kembali.
- Posisi film di halaman web dicatat setiap 20 detik di perangkat, lalu dilanjutkan bila halaman yang sama dibuka lagi, juga setelah aplikasinya mati. Hanya film terakhir yang diingat; iklan dan siaran langsung tidak dicatat.
- Halaman yang mesinnya mati dibuka lagi tanpa gambar supaya memorinya cukup untuk video. Gambar kembali normal di halaman berikutnya.

### 0.11.7 — perbaikan pemutaran video
Pemutar bawaan (Film gratis dan katalog):
- Internet yang putus sebentar disambung lagi sendiri (5 kali dalam sekitar 30 detik) sebelum tombol "Coba lagi" muncul.
- Posisi film dicatat setiap 15 detik, bukan hanya saat pemutar ditutup.
- Film yang dijeda tetap dijeda, dan pilihan subtitle, bahasa, serta kecepatan bertahan sepulang dari Home.
- Simpanan video dibatasi seperempat jatah memori aplikasi (bawaan ExoPlayer sampai 144 MB).
- Alamat HLS/DASH tanpa akhiran `.m3u8`/`.mpd` dikenali. Siaran langsung yang tertinggal kembali ke posisi terkini.
- Fokus tidak lari ke tombol di balik layar galat. Film dijeda saat headset dicabut.

Video di situs:
- Aturan putar otomatis disamakan dengan Chrome: film yang terlambat dimuat, iframe pemutar baru, dan episode berikutnya langsung diputar. Halaman depan tetap menunggu OK pertama.
- Layar penuh memakai wadah pemutar situs, jadi subtitle dan tombolnya ikut tampil. Bawah menuju tombol pemutar, Atas kembali ke video.
- Tombol putar, jeda, maju, dan mundur di remote mengatur video, juga yang berada di iframe.
- OK di layar penuh tidak lagi memutar video iklan tersembunyi.

### 0.11.8
- Garis waktu pemutar situs bisa digeser dengan kiri/kanan (10 detik; ditahan 30 lalu 60 detik), termasuk yang dibuat situs sendiri. Tujuannya tertulis di layar dan video melompat sekali setelah tombol dilepas. Volume diatur dengan cara yang sama.
- Pemutar yang belum berputar diberi bingkai, langsung terpilih begitu fokus masuk ke iframe-nya, dan OK memutarnya walau baru sampulnya yang tampak.
- Internet putus: halaman yang gagal dibuka dicoba lagi sendiri. Pemutar situs yang macet (40 detik tanpa kemajuan) atau menyerah dimuat ulang setelah situsnya bisa dihubungi, lalu film dilanjutkan.
- Mesin halaman mati berulang tidak lagi menutup browser; ada pesan dan tombol Lanjutkan. Setelah mati sekali, WebRTC (P2P) dimatikan untuk halaman itu agar lebih hemat memori.
- Film terakhir dari situs muncul di "Lanjutkan menonton", jadi bisa dilanjutkan juga setelah aplikasinya mati.

### 0.11.9
- Kecepatan geser garis waktu dihitung dari lamanya tombol ditahan (10, lalu 30 dan 60 detik), bukan dari banyaknya pengulangan. Dulu menahan 3 detik bisa melompat lebih dari 40 menit. Geseran berhenti 5 detik sebelum film tamat.
- Slider lain di halaman (misalnya penyaring harga) tidak lagi menggeser film, dan garis waktu di dalam wadah bernama "volume" tidak lagi mengubah volume.
- Film yang tamat, atau yang berhenti karena aplikasi di latar belakang, tidak lagi dianggap macet lalu dimuat ulang.
- Setelah ganti server, pemutarnya tetap terpilih. Pemutar kecil tidak lagi berbingkai ganda, dan isi pemutar tidak ditelusuri terus-menerus.
- Pesan internet putus: alamat bisa dibetulkan tanpa fokusnya direbut, Back membuka halaman sebelumnya, dan percobaan ulang berhenti selama aplikasi di latar belakang. Pergantian jaringan Wi-Fi juga dianggap putus.
- Halaman yang mesinnya mati sebelum selesai dibuka tetap dibuka lagi, bukan kembali ke layar sambutan.

### 0.11.10
- Menahan kiri/kanan, atau menekannya beberapa kali dengan cepat, menjadi satu lompatan setengah detik setelah tombol dilepas. Sebelumnya film sudah melompat di tengah penekanan, sehingga dimuat ulang berkali-kali.
- Posisi film langsung dicatat setelah digeser, dan tetap dilanjutkan di server lain yang panjang filmnya berselisih sedikit (sampai 0,5%).

### 0.12.0 — kontrol Movie 24 di atas video situs
- Video situs yang layar penuh memakai satu tampilan kontrol yang sama di semua situs: garis waktu, Putar/Jeda, mundur/maju 10 detik, Suara, Subtitle (bila situs memakai trek teks biasa), Kecepatan, dan Menu situs. Yang memutar tetap pemutar situs.
- OK jeda/putar, Kiri/Kanan menggeser, Bawah memilih tombol, Atas kembali ke garis waktu. Panel hilang setelah 5 detik, kecuali saat dijeda.
- Menu situs menuju tombol milik situs (kualitas, lewati iklan); Atas kembali ke panel.
- Dengan sentuhan, dan pada WebView lama yang melayarpenuhkan elemen videonya langsung, kontrol situs tetap dipakai.
- Rencana 0.13.0: film yang alamatnya dipasang terbuka oleh situs dibuka di pemutar bawaan, dan kembali ke cara ini bila gagal.

### 0.12.1 — perbaikan bug pemutar
Diuji di Chromium dengan Video.js, Plyr, ArtPlayer, DPlayer, Media Chrome, Clappr, xgplayer, dan Shaka.
- Menu situs memunculkan tombol situs yang sedang tersembunyi dan menjaganya tetap tampak. Tombol lewati iklan dan dialog di tengah layar dipilih lebih dulu. Setelah 20 detik tidak dipakai, kembali ke film.
- Sepulang dari iklan di iframe, atau setelah dialog situs ditutup, panel tampil lagi.
- Bila situs melarang layar penuh, panel dipakai di dalam pemutarnya. Dulu OK tidak bisa menjeda dan Kiri/Kanan tidak menggeser. Atas keluar dari panel.
- Panel menulis "Memuat…" dan "Video gagal dimuat", bukan "Langsung". OK pada video yang gagal memuat ulang pemutarnya.
- Video berulang yang dibisukan dari panel tetap bisa dinyalakan suaranya.
- Setelah film tamat, panel hilang sehingga tidak menutupi pilihan episode berikutnya.
- Pemutar komponen web (misalnya Media Chrome) dilayarpenuhkan bersama wadahnya, jadi tombol situsnya terjangkau.
- Aplikasi percobaan "Movie 24 Uji" (`./gradlew assembleUji`, kode di `app/src/uji`) dipasang berdampingan dan berisi halaman uji remote yang menilai sendiri hasilnya.

### 0.12.2 — memori TV habis
Dilaporkan di TV Xiaomi: seluruh aplikasi dimatikan Android. Diukur di Chromium dengan film HLS 6 Mbps: puncak halaman filmnya 226 MB menjadi 126 MB.
- Bagian film yang sudah ditonton dibuang dari memori; hanya 20-30 detik terakhir yang disimpan (dulu sampai sekitar 150 MB).
- Simpanan ke depan 1-2 menit, paling banyak sekitar 45 MB, di situs yang memasang hls.js secara terbuka dan di pemutar bawaan.
- Bila memori tetap habis, Android mematikan mesin halaman lebih dulu, bukan seluruh aplikasi, sehingga filmnya dibuka lagi.
- Berbagi P2P (WebRTC) mati sejak awal di perangkat ber-RAM di bawah sekitar 2,6 GB. Bisa diubah di Pengaturan.
- Pengaturan menampilkan pemakaian memori aplikasi dan RAM perangkat saat terakhir berhenti.

### 0.12.3 — batas memori untuk TV ber-RAM kecil
- Di perangkat ber-RAM di bawah sekitar 2,6 GB, video yang disimpan di memori dibatasi 36 MB per film di semua pemutar yang memakai MediaSource, juga bila setelan situsnya lebih besar. Pemutar diberi tahu lewat QuotaExceededError, seperti saat batas browser sendiri tercapai. Paling sedikit 15 detik ke depan selalu boleh disimpan.
- Sisa simpanan dari tempat yang pernah dituju sebelum film digeser ikut dibuang.
- Pengaturan mencatat pemakaian memori tertinggi dan RAM kosong terendah selama tontonan terakhir.
- Catatan pengukuran: jangan mengukur memori lewat Playwright/DevTools, karena alat itu menyimpan salinan semua unduhan.
