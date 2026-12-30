/*
 * MODUL: IntercomService.kt
 * APA INI: foreground service yang menjalankan percakapan walau layar mati.
 * CARA KERJA: mic -> VoiceGate -> Opus -> Mesh (enkripsi, BLE/Wi-Fi ke semua tetangga);
 *             paket masuk -> Mesh (dekripsi, teruskan) -> JitterBuffer per rider -> campur -> TWS.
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
import id.asep.interkom.link.BleMesh
import id.asep.interkom.link.HOST_IP
import id.asep.interkom.link.WifiLink
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

private const val TAG = "Interkom"
private const val HEARTBEAT_MS = 200L
private const val WIFI_INFO_EVERY = 10 // heartbeats (2 s)
private const val REJOIN_MS = 15_000L
private const val VOICE_IDLE_MS = 10_000L
private const val WIFI_PEER_TIMEOUT_MS = 5000L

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
        /** Playback state for one rider. */
        private inner class Voice {
            // Deeper than the default: BLE and relays deliver unevenly (adds about 40 ms delay).
            val jitter = JitterBuffer(startDepth = 5, maxDepth = 12)
            val pending = java.util.ArrayDeque<Short>()
            var decoder: OpusCodec? = null
            @Volatile var lastMs = now()
        }

        private val nodeId = 1 + SecureRandom().nextInt(Int.MAX_VALUE - 1)
        private val voices = ConcurrentHashMap<Int, Voice>()
        private val versions = ConcurrentHashMap<Int, Int>()
        private val wifiSeen = ConcurrentHashMap<String, Long>()
        private val threads = mutableListOf<Thread>()
        private lateinit var crypto: Crypto
        @Volatile private var mesh: Mesh? = null
        private var ble: BleMesh? = null
        private var wifi: WifiLink? = null
        private var wake: PowerManager.WakeLock? = null
        private var wifiLock: WifiManager.WifiLock? = null
        @Volatile private var lastWifiMs = 0L
        @Volatile private var lastJoinMs = 0L
        private val audioIn = java.util.concurrent.atomic.AtomicInteger()
        @Volatile private var updating = false
        private val version = Updater.versionCode(applicationContext)

        fun start() {
            running = true
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "interkom:audio").apply { acquire() }
            wifiLock = applicationContext.getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "interkom:wifi").apply { acquire() }
            run("Sambungan") {
                crypto = Crypto(code) // key derivation is slow, keep it off the main thread
                if (!running) return@run
                val net = Mesh(nodeId, crypto)
                mesh = net
                wifi = runCatching { WifiLink(applicationContext, ::receiveWifi, ::report) }
                    .onFailure { report("Wi-Fi tidak bisa dipakai: ${it.message}") }.getOrNull()
                // A joining phone talks first, so its link to the host exists from the start.
                if (!isHost) addWifiLink(InetAddress.getByName(HOST_IP))
                ble = BleMesh(
                    applicationContext, nodeId, crypto.groupTag(),
                    onUp = { id, send -> net.addLink(MeshLink(id, false, send)); Log.i(TAG, "link naik $id") },
                    onDown = { id -> net.removeLink(id); Log.i(TAG, "link putus $id") },
                    onData = { id, data -> net.receive(id, data, now())?.let { deliver(it, null) } },
                    onError = ::report,
                ).also { it.start() }
                if (isHost) wifi?.createGroup()
                if (!routeToHeadset(applicationContext)) report("TWS tidak terdeteksi, memakai mic/speaker HP")
                run("Mic", ::capture)
                run("Speaker", ::playback)
                heartbeat(net)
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

        private fun addWifiLink(address: InetAddress) {
            val id = "wifi-${address.hostAddress}"
            val net = mesh ?: return
            if (!net.hasLink(id)) net.addLink(MeshLink(id, true) { data, _ -> wifi?.send(address, data) })
        }

        private fun receiveWifi(address: InetAddress, data: ByteArray) {
            val net = mesh ?: return
            // Check the key before trusting a new address.
            if (crypto.open(data) == null) return
            addWifiLink(address)
            wifiSeen[address.hostAddress!!] = now()
            lastWifiMs = now()
            net.receive("wifi-${address.hostAddress}", data, now())?.let { deliver(it, address) }
        }

        private fun deliver(packet: Packet, wifiFrom: InetAddress?) {
            when (packet.type) {
                Packet.AUDIO -> voices.getOrPut(packet.source) { Voice() }.let {
                    audioIn.incrementAndGet()
                    it.lastMs = now()
                    it.jitter.push(packet.seq, packet.payload)
                }
                Packet.HEARTBEAT -> if (packet.payload.size == 4) {
                    versions[packet.source] = ByteBuffer.wrap(packet.payload).int
                }
                // Updates only travel over a direct Wi-Fi hop.
                Packet.UPDATE_OFFER -> if (wifiFrom != null) Offer.decode(packet.payload)?.let { receiveUpdate(wifiFrom, it) }
                Packet.WIFI_INFO -> if (!isHost && now() - lastWifiMs > REJOIN_MS && now() - lastJoinMs > REJOIN_MS) {
                    lastJoinMs = now()
                    wifi?.join(String(packet.payload))
                }
            }
        }

        private fun capture() {
            val frame = ByteArray(FRAME_BYTES)
            val gate = VoiceGate()
            Mic(noiseSuppression = true).use { mic ->
                OpusCodec.encoder().use { encoder ->
                    while (running && mic.read(frame)) {
                        // Only talk goes on air; with several riders, silence would flood the radio.
                        val speaking = gate.isSpeech(frame)
                        for (opus in encoder.process(frame)) {
                            if (speaking) mesh?.originate(Packet.AUDIO, opus, now())
                        }
                    }
                }
            }
        }

        private fun playback() {
            val samples = PLAYBACK_RATE / 1000 * FRAME_MS
            val out = ShortArray(samples)
            val part = ShortArray(samples)
            val track = speaker(PLAYBACK_RATE)
            try {
                while (running) {
                    out.fill(0)
                    for ((source, voice) in voices) {
                        if (now() - voice.lastMs > VOICE_IDLE_MS) {
                            voice.decoder?.close()
                            voices.remove(source)
                            continue
                        }
                        voice.jitter.pop()?.let { opus ->
                            val decoder = voice.decoder ?: OpusCodec.decoder().also { voice.decoder = it }
                            for (pcm in decoder.process(opus)) {
                                val shorts = ByteBuffer.wrap(pcm).order(ByteOrder.nativeOrder()).asShortBuffer()
                                while (shorts.hasRemaining()) voice.pending.add(shorts.get())
                            }
                        }
                        if (voice.pending.isEmpty()) continue
                        for (i in part.indices) part[i] = voice.pending.poll() ?: 0
                        mix(out, part)
                    }
                    // The blocking write paces this loop at real time.
                    track.write(out, 0, out.size)
                }
            } finally {
                voices.values.forEach { it.decoder?.close() }
                track.release()
            }
        }

        private fun heartbeat(net: Mesh) {
            var tick = 0
            var shown = ""
            while (running) {
                net.originate(Packet.HEARTBEAT, ByteBuffer.allocate(4).putInt(version).array(), now())
                val credentials = wifi?.credentials
                if (isHost && credentials != null && tick % WIFI_INFO_EVERY == 0) {
                    net.originate(Packet.WIFI_INFO, credentials.toByteArray(), now())
                }
                if (isHost) {
                    for ((address, seen) in wifiSeen) {
                        if (now() - seen > WIFI_PEER_TIMEOUT_MS) {
                            net.removeLink("wifi-$address")
                            wifiSeen.remove(address)
                        }
                    }
                }
                val members = net.members(now()).size
                val direct = net.directNeighbors(now())
                if (tick % WIFI_INFO_EVERY == 0) {
                    Log.i(TAG, "rider=$members wifi=${net.wifiNeighbors(now())} suaraMasuk=${audioIn.getAndSet(0)} buang=${ble?.takeDropped()}")
                }
                val state = if (members == 0) {
                    "Mencari rider lain"
                } else {
                    "$members rider terhubung (${members - direct.coerceAtMost(members)} lewat perantara), " +
                        if (net.wifiNeighbors(now()) > 0) "Wi-Fi + BLE" else "BLE"
                }
                if (state != shown) report(state.also { shown = it })
                tick++
                Thread.sleep(HEARTBEAT_MS)
            }
        }

        fun sendUpdate() {
            // Only a phone one Wi-Fi hop away can download from us.
            val outdated = wifiSeen.keys.any { address ->
                val peer = mesh?.neighborOn("wifi-$address")
                peer != null && (versions[peer] ?: version) < version
            }
            when {
                updating -> return
                !outdated -> report("Tidak ada HP versi lama yang tersambung langsung lewat Wi-Fi")
                else -> {
                    updating = true
                    run("Kirim update") {
                        try {
                            report("Mengirim update versi $version")
                            Updater.serve(applicationContext, crypto) {
                                mesh?.originate(Packet.UPDATE_OFFER, it.encode(), now(), ttl = 1, wifiOnly = true)
                            }
                            report("Update terkirim, minta pasangan tekan Pasang update")
                        } finally {
                            updating = false
                        }
                    }
                }
            }
        }

        private fun receiveUpdate(from: InetAddress, offer: Offer) {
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
