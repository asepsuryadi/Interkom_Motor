#!/usr/bin/env bash
# ── CEK AKHIR SESI ────────────────────────────────────────────────────────────
# LOKASI : <project>/.claude/cek-akhir.sh
# APA INI: memastikan sesi boleh ditutup: verifikasi lulus, tidak ada perubahan
#          tercecer, dan commit punya backup. Tidak pernah commit atau push sendiri.
# PAKAI  : bash .claude/cek-akhir.sh
# KELUAR : 0 = LULUS (boleh ada TAHAN) · 1 = GAGAL
# TAHAN  : menunggu keputusan Asep; bukan tugas agen untuk memperbaikinya (CLAUDE.md §12.3).
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 2
export GIT_OPTIONAL_LOCKS=0
# Di mana backup project ini? remote = git remote di luar laptop · drive = Google Drive
# belum = belum ada, menunggu keputusan Asep
BACKUP=remote
GAGAL=0
gagal() { echo "  GAGAL  $1"; GAGAL=1; }

echo "CEK AKHIR: $(basename "$PWD")"
if [ ! -f .claude/verifikasi.sh ]; then gagal "belum ada .claude/verifikasi.sh"
elif hasil="$(VERIFIKASI_PEMICU=cek-akhir bash .claude/verifikasi.sh 2>&1)"; then echo "  LULUS  verifikasi.sh"
else gagal "verifikasi.sh"; grep -A3 GAGAL <<<"$hasil" | sed 's/^/         /'; fi

if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  # Log verifikasi ditulis oleh cek di atas; bukan perubahan kerja.
  kotor="$(git status --porcelain -- . ':!.claude/verifikasi-log.tsv')"
  if [ -z "$kotor" ]; then echo "  LULUS  tidak ada perubahan tercecer"
  else gagal "$(wc -l <<<"$kotor") perubahan belum di-commit"; head -5 <<<"$kotor" | sed 's/^/         /'; fi
fi

case "$BACKUP" in
  remote)
    # Hanya URL berbentuk host:path atau skema://host yang dihitung. Path lokal ada di disk yang
    # sama, dan URL pengganti seperti TIDAK-UNTUK-PUSH bukan tujuan nyata.
    luar="$(git remote -v 2>/dev/null | awk '$3=="(push)" && $2 ~ /^[^\/:]+:/ && $2 !~ /^file:/ {print $1}')"
    if [ -z "$luar" ]; then gagal "BACKUP=remote, tetapi tidak ada remote di luar laptop"
    else
      kecuali=(); for r in $luar; do kecuali+=("--remotes=$r"); done
      # Hanya branch aktif: branch lain bisa milik sesi atau akun lain.
      n="$(git rev-list --count HEAD --not "${kecuali[@]}")"
      if [ "$n" -eq 0 ]; then echo "  LULUS  semua commit di branch ini ada di remote"
      else echo "  TAHAN  $n commit belum di-push; push menunggu izin Asep"; fi
    fi ;;
  drive)
    # Drive diisi sync-documents.timer; bila timer mati, file baru tidak punya backup.
    if systemctl --user is-active --quiet sync-documents.timer; then echo "  LULUS  sinkron Google Drive aktif"
    else echo "  TAHAN  sinkron Google Drive tidak aktif; perubahan hari ini belum punya backup"; fi ;;
  *) echo "  TAHAN  project ini belum punya backup yang ditetapkan" ;;
esac
exit $GAGAL
