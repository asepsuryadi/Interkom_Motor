# Status uji dan pekerjaan lanjutan

Kondisi per 31 Des 2026, versi 0.4.1.

| Item | Status | Catatan |
|---|---|---|
| Unit test (24) dan lint | PASS | |
| Suara 2 HP lewat Wi-Fi | PASS | log: tidak ada frame terbuang |
| Suara lewat BLE saja | FAIL | putus-putus; 50 sampai 104 dari sekitar 100 frame terbuang per 2 detik |
| Back men-minimize | PASS | |
| Update antar HP | PASS | 0.3.0 ke 0.3.2; belum diulang di 0.4.x |
| Jarak antar rider | NOT RUN | di dalam ruangan tidak dapat posisi GPS |
| Mode dengar, siaran host, player mengecil | NOT RUN | |
| Mesh 3 HP, layar mati, di atas motor | NOT RUN | |

## Pekerjaan lanjutan

1. Nama dan sandi Wi-Fi diturunkan dari kode grup, supaya tidak menunggu BLE.
2. BLE: gabung 3 frame per paket dan turunkan bitrate ke 16 kbps.
3. Pesan gagal yang lama dihapus setelah tersambung.
4. Berbagi musik dari host; perlu diuji apakah Spotify bisa ditangkap.
