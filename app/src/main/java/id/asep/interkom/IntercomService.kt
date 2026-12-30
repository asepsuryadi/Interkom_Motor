/*
 * MODUL: IntercomService.kt
 * APA INI: foreground service yang menjalankan percakapan walau layar mati.
 * CARA KERJA: mic -> Opus -> enkripsi -> BLE dan/atau Wi-Fi (dipilih LinkSelector);
 *             paket masuk -> dekripsi -> JitterBuffer -> Opus -> TWS.
 */
package id.asep.interkom

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import id.asep.interkom.audio.*
import id.asep.interkom.core.*
import id.asep.interkom.link.BleLink
import id.asep.interkom.link.WifiLink
import java.nio.ByteBuffer
import kotlin.concurrent.thread

private const val TAG = "Interkom"
private const val HEARTBEAT_MS = 200L
private const val WIFI_INFO_EVERY = 10 // heartbeats (2 s)
private const val REJOIN_MS = 15_000L

class IntercomService : Service() {
    @Volatile private var running = false
    private var session: Session? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == SEND_UPDATE) {
            session?.sendUpdate() ?: stopSelf()
            return START_NOT_STICKY
        }
        val code = intent?.getStringExtra(CODE)
        if (code == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (session == null) {
            // The microphone service type only exists from Android 11.
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            startForeground(1, notification(), type)
            active = true
            session = Session(intent.getBooleanExtra(HOST, false), code).also { it.start() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        session?.stop()
        session = null
        active = false
        report("Berhenti")
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("interkom", "Interkom", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "interkom").setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Interkom aktif").setContentIntent(open).setOngoing(true).build()
    }

    private inner class Session(private val isHost: Boolean, private val code: String) {
        private val jitter = JitterBuffer()
        private val selector = LinkSelector()
        private val threads = mutableListOf<Thread>()
        private lateinit var crypto: Crypto
        private var ble: BleLink? = null
        private var wifi: WifiLink? = null
        private var wake: PowerManager.WakeLock? = null
        private var wifiLock: WifiManager.WifiLock? = null
        @Volatile private var lastPeerMs = 0L
        @Volatile private var lastWifiMs = 0L
        @Volatile private var lastJoinMs = 0L
        private val received = java.util.concurrent.atomic.AtomicIntegerArray(8)
        @Volatile private var updating = false
        @Volatile private var peerVersion: Int? = null
        private val version = Updater.versionCode(applicationContext)

        fun sendUpdate() {
            val peer = peerVersion
            when {
                updating -> return
                selector.route(now()) == Route.BLE -> report("Update butuh Wi-Fi, tunggu status Wi-Fi")
                peer == null -> report("Pasangan memakai versi lama, pasang lewat USB dulu")
                peer >= version -> report("Pasangan sudah versi $peer, tidak perlu update")
                else -> {
                    updating = true
                    run("Kirim update") {
                        try {
                            report("Mengirim update versi $version")
                            Updater.serve(applicationContext, crypto) {
                                transmit(Packet(Packet.UPDATE_OFFER, 0, 0, it.encode()), Route.BOTH)
                            }
                            report("Update terkirim, minta pasangan tekan Pasang update")
                        } finally {
                            updating = false
                        }
                    }
                }
            }
        }

        private fun receiveUpdate(offer: Offer) {
            val from = wifi?.peerAddress ?: return
            if (updating || offer.versionCode <= version) return
            updating = true
            run("Terima update") {
                try {
                    report("Menerima update versi ${offer.versionCode}")
                    Updater.download(applicationContext, from, crypto, offer)
                    report("Update diterima, tekan Pasang update")
                } finally {
                    updating = false
                }
            }
        }

        fun start() {
            running = true
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "interkom:audio").apply { acquire() }
            wifiLock = applicationContext.getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "interkom:wifi").apply { acquire() }
            run("Sambungan") {
                crypto = Crypto(code) // key derivation is slow, keep it off the main thread
                if (!running) return@run
                wifi = runCatching { WifiLink(applicationContext, isHost, ::receiveWifi, ::report) }
                    .onFailure { report("Wi-Fi tidak bisa dipakai: ${it.message}") }.getOrNull()
                ble = BleLink(applicationContext, { receive(it) }, ::report).also {
                    if (isHost) it.startHost() else it.startClient()
                }
                if (isHost) wifi?.createGroup()
                if (!routeToHeadset(applicationContext)) report("TWS tidak terdeteksi, memakai mic/speaker HP")
                run("Mic", ::capture)
                run("Speaker", ::playback)
                heartbeat()
            }
        }

        private fun run(name: String, block: () -> Unit) {
            val t = thread(name = name, start = false) {
                try {
                    block()
                } catch (e: InterruptedException) {
                    // stop() was called
                } catch (e: Exception) {
                    report("$name berhenti: ${e.message}")
                }
            }
            synchronized(threads) { threads += t }
            t.start()
        }

        private fun capture() {
            var seq = 0
            val frame = ByteArray(FRAME_BYTES)
            Mic(noiseSuppression = true).use { mic ->
                OpusCodec.encoder().use { encoder ->
                    while (running && mic.read(frame)) {
                        for (opus in encoder.process(frame)) {
                            transmit(Packet(Packet.AUDIO, seq, now().toInt(), opus), selector.route(now()))
                            seq = (seq + 1) and 0xFFFF
                        }
                    }
                }
            }
        }

        private fun playback() {
            val silence = ByteArray(PLAYBACK_RATE / 1000 * FRAME_MS * 2)
            val track = speaker(PLAYBACK_RATE)
            try {
                OpusCodec.decoder().use { decoder ->
                    while (running) {
                        val opus = jitter.pop()
                        // The blocking write paces this loop at real time.
                        if (opus == null) track.write(silence, 0, silence.size)
                        else for (pcm in decoder.process(opus)) track.write(pcm, 0, pcm.size)
                    }
                }
            } finally {
                track.release()
            }
        }

        private fun heartbeat() {
            var tick = 0
            var shown = ""
            while (running) {
                // Heartbeats go over both links so each side can tell when Wi-Fi comes back.
                val info = ByteBuffer.allocate(4).putInt(version).array()
                transmit(Packet(Packet.HEARTBEAT, 0, now().toInt(), info), Route.BOTH)
                val credentials = wifi?.credentials
                if (isHost && credentials != null && tick % WIFI_INFO_EVERY == 0 && selector.route(now()) == Route.BLE) {
                    Log.i(TAG, "kirim WIFI_INFO")
                    transmit(Packet(Packet.WIFI_INFO, 0, 0, credentials.toByteArray()), Route.BLE)
                }
                if (tick % WIFI_INFO_EVERY == 0) {
                    Log.i(TAG, "route=${selector.route(now())} wifi=${wifi != null} grup=${credentials != null} pasangan=${now() - lastPeerMs}ms rx=$received buang=${ble?.takeDropped()}")
                }
                val state = when {
                    now() - lastPeerMs > 2000 -> "Belum ada suara dari pasangan"
                    selector.route(now()) == Route.WIFI -> "Ngobrol lewat Wi-Fi"
                    else -> "Ngobrol lewat BLE"
                }
                if (state != shown) report(state.also { shown = it })
                tick++
                Thread.sleep(HEARTBEAT_MS)
            }
        }

        private fun transmit(packet: Packet, route: Route) {
            val sealed = crypto.seal(packet.encode())
            if (route.ble) ble?.send(sealed, packet.type == Packet.AUDIO)
            if (route.wifi) wifi?.send(sealed)
        }

        private fun receiveWifi(sealed: ByteArray): Boolean {
            if (!receive(sealed)) return false
            lastWifiMs = now()
            selector.onWifiReceived(lastWifiMs)
            return true
        }

        private fun receive(sealed: ByteArray): Boolean {
            val packet = crypto.open(sealed)?.let(Packet::decode)
            if (packet == null) {
                report("Paket ditolak: pastikan kode di kedua HP sama")
                return false
            }
            lastPeerMs = now()
            received.incrementAndGet(packet.type.toInt() and 7)
            when (packet.type) {
                Packet.AUDIO -> jitter.push(packet.seq, packet.payload)
                Packet.HEARTBEAT -> if (packet.payload.size == 4) peerVersion = ByteBuffer.wrap(packet.payload).int
                Packet.UPDATE_OFFER -> Offer.decode(packet.payload)?.let(::receiveUpdate)
                Packet.WIFI_INFO -> if (!isHost && now() - lastWifiMs > REJOIN_MS && now() - lastJoinMs > REJOIN_MS) {
                    Log.i(TAG, "terima WIFI_INFO, wifi=${wifi != null}")
                    lastJoinMs = now()
                    wifi?.join(String(packet.payload))
                }
            }
            return true
        }

        private fun now() = SystemClock.elapsedRealtime()

        fun stop() {
            running = false
            ble?.close()
            wifi?.close()
            val all = synchronized(threads) { threads.toList() }
            all.forEach { it.interrupt() }
            all.forEach { it.join(1000) }
            releaseHeadset(applicationContext)
            wake?.release()
            wifiLock?.release()
        }
    }

    companion object {
        private const val HOST = "host"
        private const val CODE = "code"
        private const val SEND_UPDATE = "id.asep.interkom.SEND_UPDATE"

        @Volatile var active = false
            private set
        @Volatile var listener: ((String) -> Unit)? = null
        @Volatile var lastStatus = "Siap"
            private set

        fun report(status: String) {
            Log.i(TAG, "status: $status")
            lastStatus = status
            listener?.invoke(status)
        }

        fun start(context: Context, host: Boolean, code: String) {
            context.startForegroundService(
                Intent(context, IntercomService::class.java).putExtra(HOST, host).putExtra(CODE, code),
            )
        }

        fun sendUpdate(context: Context) {
            context.startService(Intent(context, IntercomService::class.java).setAction(SEND_UPDATE))
        }

        fun stop(context: Context) = context.stopService(Intent(context, IntercomService::class.java))
    }
}
