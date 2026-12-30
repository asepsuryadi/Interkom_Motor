# Kriteria Sukses — Interkom_Motor

**Jenis project:** kode
**Dipasang:** 2026-12-31
**Diperiksa oleh:** `.claude/verifikasi.sh`

> Berkas ini adalah **kontrak**: pekerjaan di project ini dianggap selesai hanya
> bila seluruh kriteria di bawah terpenuhi. Tulis kriteria **sebelum** mengerjakan,
> bukan sesudah — kriteria yang disusun belakangan cenderung menyesuaikan diri
> dengan hasil, dan itu bukan verifikasi melainkan pembenaran.

---

## Cara memakainya

```bash
bash .claude/verifikasi.sh
```

Keluar `0` = semua lulus · `1` = masih ada temuan.

**Siklus loop tertutup:**

```
kriteria ditulis dulu  →  kerjakan  →  jalankan verifikasi  →
GAGAL? perbaiki & ulangi  →  LULUS? baru lapor
```

Agent menjalankan siklus ini sendiri sampai lulus (maksimal 3 putaran) sebelum
melapor. Yang ditinjau manusia adalah **hasil**, bukan tiap langkah.

**Vonis saat melapor** (CLAUDE.md global §12.3):

| Vonis | Kapan | Tindakan |
|---|---|---|
| LULUS | semua cek lolos | selesai |
| GAGAL | temuan jelas teknis (tautan mati, sintaks, berkas kosong) | perbaiki & ulangi |
| TAHAN | temuan bermuatan penilaian (ganti nama/hapus dokumen, pilih antar dokumen berbeda isi, ubah angka teknis) | jangan diperbaiki — laporkan opsi + rekomendasi ke pemilik project |

Kriteria di berkas ini hanya untuk cek **ya/tidak**. Saran mutu ditulis terpisah
di laporan dan tidak pernah menahan vonis LULUS.

---

## Kriteria otomatis (diperiksa mesin)

- [ ] Unit test, build APK, dan lint lulus
- [ ] Tidak ada data pribadi (path home, email, kunci, kata di `kata-terlarang.txt`) di file yang akan dipublikasikan
- [ ] Versi di wiki sama dengan versi aplikasi
- [ ] Tidak ada tautan markdown mati, file .md kosong, atau penanda FIXME/XXX/HACK

---

## Kriteria manual (di HP nyata)

- [ ] Perubahan yang menyentuh suara, link, atau layar dicoba di HP, atau ditulis NOT RUN
- [ ] `versionCode` naik kalau APK akan dikirim ke HP lain
- [ ] Markdown wiki berubah: bangun ulang Techpedia

---

## Catatan perubahan

| Tanggal | Perubahan |
|---|---|
| 2026-12-31 | Kerangka dipasang otomatis; cek disesuaikan untuk Android/Kotlin |
