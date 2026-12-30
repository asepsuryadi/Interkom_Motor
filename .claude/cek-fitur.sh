#!/usr/bin/env bash
# ── CEK DAFTAR FITUR ──────────────────────────────────────────────────────────
# LOKASI : <project>/.claude/cek-fitur.sh
# APA INI: menjalankan perintah uji tiap fitur di .claude/fitur.tsv, lalu menulis
#          statusnya. PASS hanya berasal dari script ini, tidak diketik tangan.
# PAKAI  : bash .claude/cek-fitur.sh [ID ...]   (tanpa ID = semua fitur)
# KELUAR : 0 = tidak ada FAIL · 1 = ada FAIL · 2 = salah pakai
# KOLOM  : id  fitur  perintah_uji  status  bukti   (pemisah: TAB)
#          perintah_uji "-" = belum bisa diuji; status BLOCKED/DEFERRED dibiarkan,
#          selain itu menjadi NOT RUN.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 2
T=.claude/fitur.tsv
[ -f "$T" ] || { echo "Tidak ada $T. Buat dulu dengan kolom: id, fitur, perintah_uji, status, bukti."; exit 2; }
for id in "$@"; do
  cut -f1 "$T" | grep -qxF -- "$id" || { echo "ID '$id' tidak ada di $T"; exit 2; }
done
BARU="$(mktemp)"; trap 'rm -f "$BARU"' EXIT
VERSI="$(git rev-parse --short HEAD 2>/dev/null || echo tanpa-git)"
# Bukti harus menunjuk kode yang diuji; commit saja menipu bila ada perubahan lokal.
[ -n "$(git status --porcelain -- . ':!.claude' 2>/dev/null)" ] && VERSI="$VERSI+lokal"
GAGAL=0
while IFS=$'\t' read -r id fitur uji status bukti <&3 || [ -n "$id" ]; do
  if [ "$id" != id ] && { [ $# -eq 0 ] || [[ " $* " == *" $id "* ]]; }; then
    if [ "$uji" = "-" ]; then
      case "$status" in BLOCKED|DEFERRED) ;; *) status="NOT RUN"; bukti="-" ;; esac
    else
      if bash -c "$uji" >/dev/null 2>&1 </dev/null; then status=PASS; else status=FAIL; GAGAL=1; fi
      bukti="$(date +%F) $VERSI"
    fi
    printf '  %-8s  %s  %s\n' "$status" "$id" "$fitur"
  fi
  printf '%s\t%s\t%s\t%s\t%s\n' "$id" "$fitur" "$uji" "$status" "$bukti" >> "$BARU"
done 3< "$T"
cat "$BARU" > "$T"
exit $GAGAL
