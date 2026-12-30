#!/usr/bin/env bash
# ── CEK AWAL SESI ─────────────────────────────────────────────────────────────
# LOKASI : <project>/.claude/cek-awal.sh
# APA INI: memastikan lingkungan siap sebelum mulai kerja. Hanya memeriksa;
#          tidak menyalakan service dan tidak mengubah file project.
# PAKAI  : bash .claude/cek-awal.sh
# KELUAR : 0 = SIAP · 1 = BELUM SIAP (cara memperbaiki dicetak di tiap baris)
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 2
export GIT_OPTIONAL_LOCKS=0     # git status tidak menulis index; aman untuk sesi lain
readonly BATAS_DETIK=60         # satu cek tidak boleh menahan awal sesi lebih lama
KURANG=0

# siap <nama> <cara memperbaiki> <perintah...> : exit code 0 = siap
siap() {
  local nama="$1" cara="$2"; shift 2
  if timeout "$BATAS_DETIK" "$@" >/dev/null 2>&1; then echo "  SIAP        $nama"
  else echo "  BELUM SIAP  $nama → $cara"; KURANG=1; fi
}

echo "CEK AWAL: $(basename "$PWD")"
# ── Umum: konteks yang perlu diketahui sesi baru ──
if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "  INFO        branch $(git branch --show-current), $(git status --porcelain | wc -l) perubahan belum di-commit"
fi
# Checkout yang tertinggal membuat sesi mengerjakan versi lama (memakai hasil fetch terakhir).
UTAMA="$(git symbolic-ref -q --short refs/remotes/origin/HEAD 2>/dev/null)"
if [ -n "$UTAMA" ]; then
  n="$(git rev-list --count "HEAD..$UTAMA" 2>/dev/null || echo 0)"
  [ "$n" -gt 0 ] && echo "  INFO        tertinggal $n commit dari $UTAMA; pastikan ini versi yang benar"
fi
[ -f .claude/verifikasi-log.tsv ] && echo "  INFO        verifikasi terakhir: $(tail -1 .claude/verifikasi-log.tsv | tr '\t' ' ')"

# ── Khusus project: ISI SESUAI PROJECT, hapus yang tidak berlaku ──
siap "JDK 17"      "pasang openjdk-17-jdk"                 test -x /usr/lib/jvm/java-17-openjdk-amd64/bin/javac
siap "Android SDK" "isi sdk.dir di local.properties"      bash -c 'test -d "$(sed -n s/^sdk.dir=//p local.properties)"'
siap "Build"       "JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew assembleDebug" \
  env JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew -q compileDebugKotlin

exit $KURANG
