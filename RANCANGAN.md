# Rancangan: Interkom Motor (Android, BLE + Wi-Fi, tanpa internet)

Versi 0.1 (30 Desember 2026). Nama project masih sementara.

Dokumen ini menjelaskan rancangan aplikasi ngobrol HP ke HP memakai TWS di atas motor.
Angka jangkauan, latensi, dan bitrate di sini adalah **perkiraan rancangan**, belum diukur.

## 1. Lingkup versi pertama

| Masuk | Belum masuk |
|---|---|
| 2 HP, dua arah sekaligus (full duplex) | Rombongan lebih dari 2 |
| Offline: BLE dan Wi-Fi Direct | Internet / WebRTC |
| TWS biasa (HFP) atau LE Audio | Musik atau navigasi bersamaan |
| Jalan saat layar mati | iOS |

Asumsi: boncengan atau dua motor yang berdekatan. Minimum **Android 10** (API 29) di kedua HP.

## 2. Arsitektur

```mermaid
flowchart LR
  subgraph A[HP A]
    A1[Mic TWS] --> A2[Peredam noise + VAD] --> A3[Encoder Opus] --> A4[Link Manager]
  end
  subgraph B[HP B]
    B4[Link Manager] --> B3[Jitter buffer] --> B2[Decoder Opus] --> B1[Speaker TWS]
  end
  A4 <-- "BLE: kontrol + audio cadangan" --> B4
  A4 <-- "Wi-Fi Direct UDP: audio utama" --> B4
```

Arah B ke A memakai rantai yang sama.

## 3. Peran BLE dan Wi-Fi

| | BLE | Wi-Fi Direct |
|---|---|---|
| Tugas | menemukan pasangan, pairing, kontrol, audio cadangan | audio utama |
| Transport | L2CAP CoC (API 29) | UDP |
| Perkiraan jangkauan | sekitar 10 m | puluhan meter |
| Sifat | hemat daya, cepat tersambung | lebih jauh, lebih boros |

**Urutan sambung**
1. HP A (host) melakukan BLE advertising dengan service UUID aplikasi; HP B memindai.
2. B membaca nomor PSM lewat GATT, lalu membuka kanal L2CAP. Audio sudah bisa jalan di sini.
3. A membuat grup Wi-Fi Direct dengan nama dan passphrase acak, lalu mengirimnya lewat BLE.
4. B bergabung memakai kredensial itu, sehingga tidak perlu memilih perangkat manual.
5. Audio pindah ke UDP. Kanal BLE tetap terbuka.

**Perpindahan link**
- Heartbeat tiap 200 ms di kedua link.
- Tidak ada paket Wi-Fi selama 600 ms: kirim audio lewat BLE.
- Wi-Fi stabil lagi selama 3 detik: kembali ke UDP.
- Saat berpindah, kirim lewat keduanya sebentar; penerima membuang duplikat berdasarkan nomor urut.
- L2CAP adalah stream yang mengirim ulang paket hilang, jadi antrean bisa menumpuk. Pengirim
  membuang frame yang umurnya lebih dari 100 ms agar suara tidak makin tertinggal.

## 4. Audio

| Parameter | Nilai rancangan |
|---|---|
| Sumber | `AudioRecord`, `VOICE_COMMUNICATION` |
| Sample rate | 16 kHz mono |
| Codec | Opus (libopus lewat NDK, agar FEC bisa diatur) |
| Frame | 20 ms (50 paket per detik) |
| Bitrate | 24 kbps, sekitar 60 byte per frame |
| Jitter buffer | adaptif, 40 sampai 120 ms |
| Routing ke TWS | `setCommunicationDevice` (API 31+), `startBluetoothSco` (API 29-30) |

**Format paket**

| Field | Byte | Isi |
|---|---|---|
| versi/tipe | 1 | audio, heartbeat, kontrol |
| nomor urut | 2 | deteksi hilang dan duplikat |
| timestamp | 4 | jitter buffer |
| payload | variabel | frame Opus |

**Latensi ujung ke ujung:** perkiraan 250 sampai 400 ms. Bagian terbesar ada di dua sambungan
Bluetooth ke TWS, yang tidak bisa dikendalikan aplikasi.

**Mode bicara:** default mic terbuka dengan peredam noise (RNNoise). VOX sebagai opsi, karena angin
bisa memicunya terus-menerus.

## 5. Komponen aplikasi (Kotlin)

| Modul | Tanggung jawab |
|---|---|
| `IntercomService` | foreground service (`microphone` + `connectedDevice`) |
| `AudioEngine` | capture, playback, routing TWS |
| `VoiceProcessor` | peredam noise, VAD, encode, decode |
| `BleLink` | advertising, scan, GATT, L2CAP |
| `WifiLink` | grup Wi-Fi Direct, socket UDP |
| `LinkManager` | pilih link, heartbeat, buang duplikat |
| `MainActivity` | dua tombol: "Jadi host" dan "Gabung", status link |

Izin: `RECORD_AUDIO`, `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`,
`NEARBY_WIFI_DEVICES` (Android 13+), `ACCESS_FINE_LOCATION` (Android 12 ke bawah), notifikasi.

Keamanan: pairing pertama dikonfirmasi dengan kode 6 digit di kedua HP, payload audio dienkripsi
(AES-GCM).

## 6. Risiko

| Risiko | Dampak | Cara mengetahui lebih awal |
|---|---|---|
| Suara angin di mic TWS | obrolan tidak jelas | Tahap 0 dan 1 |
| BLE, Wi-Fi, dan TWS berebut frekuensi 2,4 GHz | suara putus-putus | Tahap 3; coba grup Wi-Fi 5 GHz |
| Perilaku Wi-Fi Direct beda antar merek HP | gagal sambung | uji di dua HP asli sejak Tahap 3 |
| Penghemat baterai mematikan service | putus saat layar mati | uji 30 menit layar mati |

## 7. Tahapan

| Tahap | Isi | Lulus bila |
|---|---|---|
| 0 | Telepon WhatsApp dengan TWS + helm di motor | lawan bicara paham |
| 1 | Satu HP: rekam dari mic TWS saat berkendara, dengan dan tanpa peredam noise | rekaman jelas |
| 2 | Dua HP: suara lewat BLE L2CAP | ngobrol 10 menit tanpa putus di jarak 2 m |
| 3 | Tambah Wi-Fi Direct | audio lewat UDP, tercatat jarak putusnya |
| 4 | Perpindahan link otomatis | matikan Wi-Fi, suara lanjut lewat BLE |
| 5 | Poles: enkripsi, layar mati, baterai | 1 jam pemakaian stabil |

Emulator tidak bisa menguji Bluetooth maupun Wi-Fi Direct, jadi butuh **dua HP Android asli**.

## 8. Mesh rombongan (versi 0.3)

Setiap paket membawa id pengirim, nomor urut, dan TTL (4). HP yang menerima paket baru memakainya,
lalu meneruskannya ke semua tetangga lain dengan TTL dikurangi satu. Paket yang sudah pernah lewat
dibuang, sehingga jaringan yang melingkar tidak berputar terus.

| Lapisan | Bentuk | Batas |
|---|---|---|
| BLE L2CAP | mesh; tiap HP menyambung maksimal 3 tetangga dan menerima sambungan masuk | jangkauan per loncatan pendek |
| Wi-Fi Direct | bintang dengan pembuat grup di pusat | tidak bisa multi-loncatan |

Konsekuensi: jumlah transmisi tumbuh cepat saat rider bertambah, sehingga suara hanya dikirim saat ada
yang bicara. Perantara menambah jeda. Semua ini perkiraan sampai diuji dengan minimal 3 HP.
