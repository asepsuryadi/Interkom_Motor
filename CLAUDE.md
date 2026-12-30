# Interkom_Motor

**Isi project:** aplikasi Android (Kotlin, tanpa library luar) interkom antar HP lewat TWS saat naik motor,
memakai Wi-Fi Direct dan BLE mesh. Pre-release di GitHub publik.

## Cara menjalankan

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew testDebugUnitTest assembleDebug lintDebug
```

## Larangan

- Repo publik: nama orang, nomor seri HP, kode grup, dan nama Wi-Fi tidak masuk file project.
- Kerja di branch + PR. Pasang ke HP, push, merge, dan rilis hanya setelah diizinkan.

## Alur sesi

1. Awal sesi: `bash .claude/cek-awal.sh`
2. Setelah commit: `bash .claude/cek-fitur.sh`, lalu commit `fitur.tsv`. Status PASS tidak diketik tangan.
3. Sebelum menutup sesi: `bash .claude/cek-akhir.sh`

## Dokumen rinci

| Kebutuhan | Buka |
|---|---|
| Kriteria selesai | `.claude/KRITERIA.md` |
| Arsitektur, build, status uji | `docs/wiki/` |
| Rancangan awal | `RANCANGAN.md` |
