# Arsitektur

Kotlin native tanpa library luar (kecuali JUnit). Percakapan berjalan di foreground service.

```mermaid
flowchart LR
  MIC[Mic TWS] --> GATE[VoiceGate] --> OPUS[Opus] --> MESH[Mesh + enkripsi]
  MESH --> WIFI[Wi-Fi Direct UDP]
  MESH --> BLE[BLE L2CAP]
  WIFI --> IN[Mesh penerima] 
  BLE --> IN
  IN --> JIT[Jitter buffer per rider] --> MIX[Campur] --> TWS[TWS]
```

| Bagian | File |
|---|---|
| Layar | `MainActivity.kt`, `Ui.kt`, `Tutorial.kt` |
| Sesi percakapan | `IntercomService.kt` |
| Audio | `audio/AudioIo.kt`, `audio/OpusCodec.kt` |
| Protokol dan mesh | `core/Protocol.kt`, `core/Mesh.kt` |
| Daftar rider, jarak, mode | `core/Roster.kt`, `core/Geo.kt`, `core/Audience.kt` |
| Link | `link/BleMesh.kt`, `link/WifiLink.kt` |

## Angka penting

| Parameter | Nilai |
|---|---|
| Sampling mic | 16 kHz mono, frame 20 ms |
| Bitrate Opus | 24 kbps |
| Jitter buffer | mulai 5, maksimal 12 frame |
| TTL mesh | 4 |
| Port Wi-Fi | UDP 47015 (suara), TCP 47016 (update) |
| Heartbeat | tiap 200 ms: versi, nama, penanda peran, posisi |
| Enkripsi | AES-GCM, kunci PBKDF2 dari kode grup |

## Urutan penyambungan

1. HP saling mencari lewat BLE.
2. Host mengirim nama dan sandi Wi-Fi Direct lewat BLE.
3. HP rider masuk ke grup Wi-Fi host.

> Karena urutan ini, BLE yang gagal menunda Wi-Fi juga.
