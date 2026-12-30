# Status uji dan pekerjaan lanjutan

Kondisi per 31 Des 2026. Baris PASS/FAIL dari 0.4.1; perubahan 0.5.0 belum diuji di HP.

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

## Cek meja 0.5.0 (31 Des 2026, 2 HP)

| Item | Status | Catatan |
|---|---|---|
| Kirim dan pasang update ke 0.5.0 | PASS | lewat Wi-Fi |
| Nada dan tanda rider terputus | PASS | tercatat 3 detik setelah sambungan putus |
| Sambung lagi setelah **Gabung** | PASS | di bawah 15 detik; log: Wi-Fi tersambung 5 detik **sebelum** BLE |

## Syarat lulus uji jalan

2 motor, 30 menit, 40 sampai 60 km/jam, layar mati:

- terputus paling banyak 2 kali, tersambung lagi sendiri dalam 10 detik;
- minimal 8 dari 10 kalimat bisa diulang benar oleh pendengar;
- layar tidak disentuh selama jalan.

Fitur baru dibekukan sampai syarat ini terpenuhi.

## Ditunda

1. BLE: gabung 3 frame per paket, bitrate 16 kbps.
2. Berbagi musik dari host.
3. Pengganti host otomatis.
