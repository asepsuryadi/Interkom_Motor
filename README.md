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
3. HP A tekan **Jadi host**, muncul kode 6 digit.
4. HP B ketik kode itu, tekan **Gabung**.

## Update dari HP pasangan

1. Pasang versi baru (naikkan `versionCode`) di **satu** HP.
2. Sambungkan kedua HP sampai status "Ngobrol lewat Wi-Fi".
3. Di HP yang baru, tekan **Kirim update ke pasangan**.
4. Di HP satunya, tekan **Pasang update**, lalu konfirmasi. Sambungkan ulang setelahnya.

APK harus dibuild di laptop yang sama (kunci `~/.android/debug.keystore`); Android menolak kunci lain.

## Beda dengan rancangan 0.1

- Opus memakai MediaCodec bawaan (bukan libopus), sehingga FEC belum diatur.
- Peredam noise memakai bawaan HP (belum RNNoise); VOX belum ada.

## Keterbatasan

- Kode 6 digit bisa ditebak secara offline oleh orang yang sengaja merekam lalu lintasnya.
- Baru diuji singkat di dua HP (Android 14 dan 16): ngobrol lewat Wi-Fi Direct berjalan.
- Belum diuji: jalur cadangan BLE, layar mati, jarak, di atas motor, dan update dari HP pasangan.

## Lisensi

[MIT](LICENSE)
