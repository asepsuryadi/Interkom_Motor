# Interkom Motor

Ngobrol HP ke HP lewat TWS, tanpa internet (BLE + Wi-Fi Direct). Android 10 ke atas.
Rancangan lengkap: [RANCANGAN.md](RANCANGAN.md).

## Build

    ./gradlew test assembleDebug     # butuh JDK 17 dan Android SDK (platform 35)

Set `JAVA_HOME` ke JDK 17, dan `ANDROID_HOME` ke folder SDK (atau isi `sdk.dir` di `local.properties`).

APK: `app/build/outputs/apk/debug/app-debug.apk`

## Pakai

1. Sambungkan TWS ke HP masing-masing. Nyalakan Bluetooth dan Wi-Fi (Android 11 ke bawah: juga Lokasi).
2. Uji mic dulu: rekam dengan dan tanpa peredam noise, lalu bandingkan.
3. Satu rider tekan **Buat grup**, muncul kode 6 digit.
4. Rider lain ketik kode itu, tekan **Gabung**.

Kode disimpan di HP, jadi berikutnya cukup tekan **Buat grup** / **Gabung**. Tekan **Kode baru** kalau anggota
berganti; siapa pun yang tahu kode lama bisa ikut mendengar selama kode itu masih dipakai.

## Rombongan (mesh)

- Setiap HP meneruskan suara rider lain, sampai 4 loncatan.
- BLE membentuk mesh-nya. Wi-Fi Direct dipakai rider yang dekat dengan pembuat grup, jadi sebaiknya
  pembuat grup ada di **tengah** rombongan.
- Suara hanya dikirim saat ada yang bicara.
- Mesh tidak bisa menyambung celah: kalau tidak ada rider dalam jangkauan, sambungan putus.
- Perkiraan 3 sampai 5 rider; **belum diuji** dengan lebih dari 2 HP.

## Mode dengar dan siaran host

- **Mode dengar** (tiap rider): mic mati, hanya host yang terdengar.
- **Siaran host** (khusus host): semua rider lain hanya mendengar. Berakhir sendiri bila host tidak terjangkau.
- Player lain (musik, video) diminta mengecil selama ada suara dari interkom; reaksinya tergantung aplikasinya.
- Belum diuji di HP, termasuk apakah kualitas TWS membaik saat mic mati.

## Nama dan jarak

- Petunjuk di dalam aplikasi: **Cara pakai** (tour 6 langkah, muncul sekali setelah mengisi nama, dan bisa dibuka lagi).
- Nama diisi saat pertama kali membuka aplikasi, dan tampil di daftar rider.
- Jarak antar rider dihitung dari GPS (garis lurus, galat umumnya beberapa meter), dengan lokasi jaringan sebagai cadangan yang lebih kasar. Mati secara bawaan; nyalakan lewat tab **Alat**.
  Posisi hanya dikirim terenkripsi ke anggota grup.

## Update dari HP pasangan

1. Pasang versi baru (naikkan `versionCode`) di **satu** HP.
2. Sambungkan kedua HP sampai status menyebut "Wi-Fi". Salah satunya harus pembuat grup.
3. Di HP yang baru, tekan **Kirim update ke rider terdekat**.
4. Di HP satunya, tekan **Pasang update**, lalu konfirmasi. Sambungkan ulang setelahnya.

APK harus dibuild di laptop yang sama (kunci `~/.android/debug.keystore`); Android menolak kunci lain.

## Beda dengan rancangan 0.1

- Opus memakai MediaCodec bawaan (bukan libopus), sehingga FEC belum diatur.
- Peredam noise memakai bawaan HP (belum RNNoise); VOX belum ada.

## Keterbatasan

- Kode 6 digit bisa ditebak secara offline oleh orang yang sengaja merekam lalu lintasnya.
- Baru diuji singkat di dua HP (Android 14 dan 16): ngobrol lewat Wi-Fi Direct berjalan.
- Versi 0.3 (mesh) tidak bisa berbicara dengan versi 0.2; semua HP harus diperbarui lewat USB.
- Lewat BLE saja suara masih sering putus-putus; lewat Wi-Fi lancar (diuji 2 HP).
- Enkripsi memakai kunci dari kode 6 digit: orang yang merekam paketnya kemungkinan bisa menebak kodenya
  dengan komputer, lalu membuka suara dan posisi. Anggap cukup untuk obrolan antar teman saja.
- Belum diuji: mesh 3 HP atau lebih, layar mati, jarak antar rider, mode dengar, siaran host, pengecilan
  player, dan di atas motor.
- Sudah diuji: update dari HP pasangan lewat Wi-Fi (0.3.0 ke 0.3.2, Android 16). Aplikasi tertutup sendiri saat
  pemasangan selesai; buka lagi secara manual. Play Protect bisa meminta konfirmasi tambahan.

## Lisensi

[MIT](LICENSE)
