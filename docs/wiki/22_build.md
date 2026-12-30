# Build dan test

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew test assembleDebug lintDebug
```

- APK: `app/build/outputs/apk/debug/app-debug.apk`
- Naikkan `versionCode` di `app/build.gradle.kts` setiap versi baru, supaya update antar HP jalan.
- APK update harus ditandatangani kunci yang sama dengan yang terpasang.

> ⚠ Rilis saat ini memakai kunci debug. Bila kunci itu hilang, APK baru tidak bisa menimpa yang lama.

## Log diagnosis

```bash
adb logcat -s Interkom
```

Baris tiap 2 detik: `rider= wifi= suaraMasuk= buang=`. `buang` yang besar berarti link tidak sanggup.
