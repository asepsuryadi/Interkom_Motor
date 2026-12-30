/*
 * MODUL: Tutorial.kt
 * APA INI: isi layar "Cara pakai" di dalam aplikasi.
 * CARA KERJA: daftar bagian (judul + langkah); MainActivity menampilkan satu bagian per langkah.
 */
package id.asep.interkom

class Section(val title: String, val lines: List<String>)

val TUTORIAL = listOf(
    Section(
        "Persiapan (sebelum jalan)",
        listOf(
            "Sambungkan TWS ke HP lewat Bluetooth. Di layar awal harus tertulis \"TWS siap\".",
            "Nyalakan Bluetooth dan Wi-Fi. Wi-Fi tidak perlu tersambung ke jaringan, dan tidak perlu kuota.",
            "Jarak antar rider mati secara bawaan. Nyalakan di tab \"Alat\" kalau mau, di kedua HP.",
            "Izinkan mic, perangkat di sekitar, dan lokasi saat diminta.",
        ),
    ),
    Section(
        "Membuat grup (satu orang saja)",
        listOf(
            "Tekan \"Buat grup\". Muncul kode 6 digit.",
            "Sebutkan kode itu ke anggota.",
            "Sebaiknya pembuat grup berada di tengah rombongan.",
        ),
    ),
    Section(
        "Bergabung",
        listOf(
            "Ketik kode dari pembuat grup, lalu tekan \"Gabung\".",
            "Kode tersimpan. Lain kali cukup tekan \"Gabung\" atau \"Buat grup\".",
            "Tekan \"Kode baru\" kalau anggota rombongan berganti.",
        ),
    ),
    Section(
        "Saat ngobrol",
        listOf(
            "Langsung bicara saja. Suara terkirim saat kamu bicara, tanpa menekan tombol.",
            "Daftar menunjukkan nama rider, jalur sambungan, jarak, dan siapa yang sedang bicara.",
            "\"Mode dengar\": mic kamu mati dan hanya host yang terdengar.",
            "Musik atau video dari aplikasi lain mengecil saat ada yang bicara.",
            "Nada di TWS menandai rider yang terputus atau tersambung.",
            "Host bisa menyalakan \"Siaran host\" supaya hanya dia yang bicara.",
            "\"Lewat perantara\" artinya suaranya diteruskan oleh rider di antara kalian.",
            "Kalau tidak ada rider di antara dua orang yang berjauhan, sambungan akan terputus.",
            "Atur HP sebelum jalan. Jangan menyentuh layar saat berkendara.",
            "Setelah selesai, tekan \"Berhenti\".",
        ),
    ),
    Section(
        "Kalau bermasalah",
        listOf(
            "Rider tidak muncul: pastikan kode sama, Bluetooth menyala, dan dekatkan HP beberapa meter.",
            "Suara putus-putus: dekatkan HP, dan jangan taruh di bagian motor yang tertutup logam.",
            "Suara tidak jelas karena angin: rapatkan helm, lalu uji mic di tab \"Alat\".",
            "Ganti nama atau TWS: tekan \"Berhenti\", lalu gabung lagi.",
        ),
    ),
    Section(
        "Update aplikasi tanpa kabel",
        listOf(
            "Sambungkan kedua HP sampai jalurnya Wi-Fi. Salah satunya pembuat grup.",
            "Di HP versi baru: tab \"Alat\", tekan \"Kirim update ke rider terdekat\".",
            "Di HP satunya: tab \"Alat\", tekan \"Pasang update\", lalu setujui semua dialog.",
            "Aplikasi tertutup setelah terpasang. Buka lagi.",
        ),
    ),
)
