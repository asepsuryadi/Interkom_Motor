#!/usr/bin/env bash
# ── VERIFIKASI PROJECT ────────────────────────────────────────────────────────
# Dihasilkan oleh ~/scripts/claude-tools/general/pasang_loop_verifikasi.py
#
# APA INI : daftar cek yang menentukan apakah pekerjaan di project ini LULUS.
# PAKAI   : bash .claude/verifikasi.sh
# KELUAR  : 0 = semua lulus · 1 = ada yang gagal
#
# Kriteria dalam bahasa manusia ada di .claude/KRITERIA.md — ubah KEDUANYA
# bersama-sama kalau aturan project berubah.
#
# CATATAN: cek di bawah adalah TITIK AWAL hasil deteksi otomatis. Sesuaikan dengan
# aturan nyata project ini; cek yang tidak relevan lebih baik dihapus daripada
# dibiarkan gagal terus — loop yang selalu merah akan diabaikan orang.

set -uo pipefail
AKAR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$AKAR" || exit 2

LULUS=0; GAGAL=0; LEWAT=0
_hijau=$'\033[32m'; _merah=$'\033[31m'; _kuning=$'\033[33m'; _mati=$'\033[0m'
[ -t 1 ] || { _hijau=""; _merah=""; _kuning=""; _mati=""; }

# cek <nama> <perintah...>  — perintah harus mencetak temuan ke stdout.
# Tidak ada keluaran = lulus. Ada keluaran = gagal, dan isinya ditampilkan.
cek() {
  local nama="$1"; shift
  local keluaran
  keluaran="$("$@" 2>/dev/null)"
  if [ -z "$keluaran" ]; then
    printf "  %sLULUS%s  %s\n" "$_hijau" "$_mati" "$nama"
    LULUS=$((LULUS+1))
  else
    printf "  %sGAGAL%s  %s\n" "$_merah" "$_mati" "$nama"
    printf "%s\n" "$keluaran" | head -12 | sed 's/^/           · /'
    local sisa; sisa=$(printf "%s\n" "$keluaran" | wc -l)
    [ "$sisa" -gt 12 ] && printf "           … dan %d lagi\n" "$((sisa-12))"
    GAGAL=$((GAGAL+1))
  fi
}

# lewati <nama> <alasan> — untuk cek yang belum berlaku, agar tetap terlihat.
lewati() {
  printf "  %sLEWAT%s  %s  (%s)\n" "$_kuning" "$_mati" "$1" "$2"
  LEWAT=$((LEWAT+1))
}

# ── Folder yang TIDAK dinilai sebagai karya project ──────────────────────────
# SESUAIKAN daftar ini dengan struktur project. Aturan umumnya: kecualikan
# (a) dokumen milik pihak lain (standar, regulasi, manual vendor),
# (b) potongan/bab dari satu dokumen induk — versinya ada di induk, bukan per bab,
# (c) folder aset (foto, gambar, lampiran) yang isinya bukan dokumen.
# Menuntut aturan penamaan pada tiga hal itu hanya menghasilkan temuan palsu, dan
# cek yang selalu merah akan berhenti dibaca orang.
ABAIKAN_EKSTRA=(
  './11_RESOURCES/*'        # manual & datasheet vendor
  '*/standards/*'           # transkrip regulasi (SPLN, SE, KEPDIR, JUKNIS)
  '*/referensi/*' '*/refs/*'
  '*/bab/*'                 # bab dari satu dokumen induk
  '*/Photos_*/*' '*/foto/*' '*/gambar/*' '*/lampiran/*'
)

# berkas_project — daftar berkas yang diperiksa, sudah menyaring folder abaikan.
berkas_project() {
  local args=()
  for pola in "${ABAIKAN_EKSTRA[@]}"; do args+=( -not -path "$pola" ); done
  find . -type f "$@" \
    -not -path './.git/*'   -not -path './.claude/*' \
    -not -path './.scratch/*' -not -path './node_modules/*' \
    -not -path './.venv/*'  -not -path './venv/*' \
    -not -path './__pycache__/*' -not -path './build/*' \
    -not -path './graphify-out/*' \
    -not -path '*/arsip/*' -not -path '*/archive/*' -not -path '*/_OLD/*' \
    "${args[@]}" 2>/dev/null
}

echo "════════════════════════════════════════════════════════════════"
echo "  VERIFIKASI: $(basename "$AKAR")"
echo "  $(date '+%Y-%m-%d %H:%M')"
echo "════════════════════════════════════════════════════════════════"
echo

# ── Cek umum: berlaku untuk semua jenis project ──────────────────────────────

# Tautan relatif di markdown yang menunjuk berkas tak ada.
# MENGAPA penting: dokumen yang saling merujuk adalah tulang punggung project ini;
# tautan mati baru ketahuan saat orang lain membukanya, dan itu terlambat.
tautan_mati() {
  berkas_project -name '*.md' | while read -r f; do
    grep -oE '\]\(([^)#:]+\.(md|png|jpg|jpeg|pdf|svg|xlsx|docx))\)' "$f" 2>/dev/null \
      | sed 's/^](//; s/)$//' | while read -r t; do
        tujuan="$(dirname "$f")/$t"
        [ -e "$tujuan" ] || echo "$f → $t"
      done
  done
}
cek "Tidak ada tautan markdown yang mati" tautan_mati

# Berkas kosong (0 byte) — biasanya sisa pembuatan yang tak jadi.
berkas_kosong() { berkas_project -size 0 -name '*.md'; }
cek "Tidak ada berkas .md kosong" berkas_kosong

# ── Cek khusus project kode ──────────────────────────────────────────────────

# Penanda pekerjaan belum selesai yang tertinggal di kode SENDIRI.
# MENGAPA pustaka pihak ketiga dikecualikan: FIXME di dalam cJSON, lwIP, atau
# komponen ESP-IDF adalah urusan pemeliharanya, bukan temuan atas project ini.
# Menyalahkan kode orang lain membuat loop merah terus tanpa ada yang bisa
# diperbaiki — dan loop semacam itu akan berhenti dibaca.
kode_sendiri() {
  berkas_project \( -name '*.py' -o -name '*.c' -o -name '*.h' \
                    -o -name '*.cpp' -o -name '*.go' -o -name '*.kt' -o -name '*.kts' \) \
    -not -path '*/components/*'  -not -path '*/managed_components/*' \
    -not -path '*/third_party/*' -not -path '*/vendor/*' \
    -not -path '*/external/*'    -not -path '*/deps/*' \
    -not -path '*/lib/*'         -not -path '*/libs/*'
}
penanda_tertinggal() {
  kode_sendiri | xargs -r grep -nE '\b(FIXME|XXX|HACK)\b' 2>/dev/null | head -20
}
cek "Tidak ada penanda FIXME/XXX/HACK yang tertinggal" penanda_tertinggal

# ── Android ──
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
build_android() {
  local h
  h="$(./gradlew --console=plain testDebugUnitTest assembleDebug lintDebug 2>&1)" \
    || grep -E '^e:|FAIL|error|BUILD' <<<"$h" | head -10
}
cek "Unit test, build APK, dan lint lulus" build_android

# Repo publik: data pribadi tidak boleh ikut. Kata khusus (nama, nomor seri, kode grup) disimpan
# di .claude/kata-terlarang.txt yang tidak di-commit, supaya daftarnya sendiri tidak terpublikasi.
data_pribadi() {
  local file=.claude/kata-terlarang.txt
  git ls-files -co --exclude-standard | grep -v '^LICENSE$' | xargs -r grep -InE '/home/[a-z]+/|[A-Za-z0-9._%+-]+@gmail\.com|BEGIN [A-Z ]*PRIVATE KEY' 2>/dev/null \
    | grep -v '^\.claude/verifikasi\.sh:'
  [ -s "$file" ] && git ls-files -co --exclude-standard | xargs -r grep -InFf "$file" 2>/dev/null
}
cek "Tidak ada data pribadi di file yang akan dipublikasikan" data_pribadi

# Versi di wiki dan README harus mengikuti versi aplikasi.
versi_wiki() {
  local v; v="$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)"
  grep -q "$v" docs/wiki/01_ringkasan.md || echo "docs/wiki/01_ringkasan.md belum menyebut versi $v"
}
cek "Versi wiki sama dengan versi aplikasi" versi_wiki

echo
echo "────────────────────────────────────────────────────────────────"
printf "  Lulus: %d   Gagal: %d   Lewat: %d\n" "$LULUS" "$GAGAL" "$LEWAT"

# ── Jejak pemakaian loop (ditambahkan 29 Sep 2026) ──
# MENGAPA: tanpa jejak, alat ukur tidak bisa membedakan "loop lulus karena
# project sehat" dari "loop tidak pernah dijalankan sejak project berubah".
# Satu baris per jalan. VERIFIKASI_PEMICU diisi ukur_kematangan_ai.py saat ia
# yang menjalankan, supaya tindakan MENGUKUR tidak terhitung sebagai PEMAKAIAN.
# Gagal menulis log TIDAK boleh mengubah hasil verifikasi — karena itu `|| true`.
_LOG="$AKAR/.claude/verifikasi-log.tsv"
[ -f "$_LOG" ] || printf "waktu\thasil\tlulus\tgagal\tlewat\tpemicu\n" > "$_LOG" 2>/dev/null || true
printf "%s\t%s\t%d\t%d\t%d\t%s\n" "$(date -Iseconds)" \
  "$([ "$GAGAL" -eq 0 ] && echo LULUS || echo GAGAL)" "$LULUS" "$GAGAL" "$LEWAT" \
  "${VERIFIKASI_PEMICU:-manual}" >> "$_LOG" 2>/dev/null || true

if [ "$GAGAL" -eq 0 ]; then
  echo "  ✅ SEMUA KRITERIA TERPENUHI"
  echo "────────────────────────────────────────────────────────────────"
  exit 0
else
  echo "  ❌ MASIH ADA TEMUAN — perbaiki lalu jalankan lagi"
  echo "────────────────────────────────────────────────────────────────"
  exit 1
fi
