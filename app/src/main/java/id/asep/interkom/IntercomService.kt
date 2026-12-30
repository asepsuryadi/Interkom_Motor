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

/** What the screen shows about a running session. */
data class TalkState(
    val active: Boolean = false,
    val code: String = "",
    val riders: List<Rider> = emptyList(),
    val sending: Boolean = false,
    val gps: String = "",
    val host: Boolean = false,
    val listenOnly: Boolean = false,
    val broadcast: Boolean = false,
    val muted: Boolean = false,
    val hostReachable: Boolean = true, // false only once the service has looked for one
)

const val PREFS = "interkom"
const val PREF_SHARE_LOCATION = "share_location"

class IntercomService : Service() {
    @Volatile private var running = false
    private var session: Session? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == SET_AUDIENCE) {
            val on = intent.getBooleanExtra(ON, false)
            session?.setAudience(intent.getBooleanExtra(HOST, false), on) ?: stopSelf()
            return START_NOT_STICKY
        }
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
            // Android rejects the location type without the permission.
            if (hasLocationPermission(this)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            startForeground(1, notification(), type)
            active = true
            EventLog.init(applicationContext)
            publish(TalkState(active = true, code = code, host = intent.getBooleanExtra(HOST, false)))
            val name = intent.getStringExtra(NAME).orEmpty()
            session = Session(intent.getBooleanExtra(HOST, false), code, name).also { it.start() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        session?.stop()
        session = null
        active = false
        publish(TalkState())
        report("")
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("interkom", "Interkom", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "interkom").setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Interkom aktif").setContentIntent(open).setOngoing(true).build()
    }

    private inner class Session(private val isHost: Boolean, private val code: String, private val name: String) {
        private val roster = Roster()
        private val watch = ConnectionWatch()
        private val tones = Tones()
        @Volatile private var connected = 0
        private val gps = Gps(applicationContext)
        private val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        @Volatile private var sending = false
        private val audience = Audience(isHost)

        fun setAudience(forHost: Boolean, on: Boolean) {
            if (forHost) audience.broadcast = on else audience.listenOnly = on
        }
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
        /** "name\npassphrase" to join; hosts older than 0.5 overwrite it with their own over BLE. */
        @Volatile private var wifiTarget: String? = null
        private val audioIn = java.util.concurrent.atomic.AtomicInteger()
        @Volatile private var updating = false
        private val version = Updater.versionCode(applicationContext)

        fun start() {
            running = true
            EventLog.add("mulai versi=$version peran=${if (isHost) "host" else "rider"}")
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
                    onUp = { id, send -> net.addLink(MeshLink(id, false, send)); note("BLE naik $id") },
                    onDown = { id -> net.removeLink(id); note("BLE putus $id") },
                    onData = { id, data -> net.receive(id, data, now())?.let { deliver(it, null) } },
                    // Failed dials to further phones are noise once someone is connected.
                    onError = { if (connected == 0) report(it) else note(it) },
                ).also { it.start() }
                if (isHost) wifi?.createGroup(crypto.wifiInfo()) else wifiTarget = crypto.wifiInfo()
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
                    roster.audio(packet.source, now())
                    audioIn.incrementAndGet()
                    it.lastMs = now()
                    it.jitter.push(packet.seq, packet.payload)
                }
                Packet.HEARTBEAT -> Hello.decode(packet.payload)?.let {
                    versions[packet.source] = it.version
                    roster.heartbeat(packet.source, it, now())
                    if (it.flags and FLAG_HOST != 0) {
                        audience.hostHello(packet.source, it.flags and FLAG_BROADCAST != 0, now())
                    }
                }
                // Updates only travel over a direct Wi-Fi hop.
                Packet.UPDATE_OFFER -> if (wifiFrom != null) Offer.decode(packet.payload)?.let { receiveUpdate(wifiFrom, it) }
                Packet.WIFI_INFO -> if (!isHost) wifiTarget = String(packet.payload)
            }
        }

        private fun capture() {
            while (running) {
                if (audience.muted(now())) {
                    sending = false
                    releaseHeadset(applicationContext)
                    while (running && audience.muted(now())) Thread.sleep(HEARTBEAT_MS)
                } else {
                    if (!routeToHeadset(applicationContext)) report("TWS tidak terdeteksi, memakai mic/speaker HP")
                    talk()
                }
            }
        }

        /** Sends the mic until the session stops or this rider is muted. */
        private fun talk() {
            val frame = ByteArray(FRAME_BYTES)
            val gate = VoiceGate()
            Mic(noiseSuppression = true).use { mic ->
                OpusCodec.encoder().use { encoder ->
                    while (running && !audience.muted(now()) && mic.read(frame)) {
                        // Only talk goes on air; with several riders, silence would flood the radio.
                        val speaking = gate.isSpeech(frame)
                        sending = speaking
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
            var listening = audience.muted(now())
            var track = speaker(PLAYBACK_RATE, media = listening)
            val ducker = Ducker(applicationContext)
            try {
                while (running) {
                    if (audience.muted(now()) != listening) {
                        listening = !listening
                        track.release()
                        track = speaker(PLAYBACK_RATE, media = listening)
                    }
                    out.fill(0)
                    var heard = false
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
                        // Others are still received (and relayed), just not played.
                        if (audience.hears(source, now())) {
                            mix(out, part)
                            heard = true
                        }
                    }
                    ducker.update(heard, now())
                    // The blocking write paces this loop at real time.
                    track.write(out, 0, out.size)
                }
            } finally {
                voices.values.forEach { it.decoder?.close() }
                track.release()
                ducker.release()
            }
        }

        private fun heartbeat(net: Mesh) {
            var tick = 0
            while (running) {
                val share = prefs.getBoolean(PREF_SHARE_LOCATION, false)
                gps.enable(share)
                val position = gps.position()
                val flags = (if (isHost) FLAG_HOST else 0) or
                    (if (audience.muted(now())) FLAG_LISTENING else 0) or
                    (if (isHost && audience.broadcast) FLAG_BROADCAST else 0)
                net.originate(Packet.HEARTBEAT, Hello(version, name, position, flags).encode(), now())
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
                val target = wifiTarget
                if (target != null && now() - lastWifiMs > REJOIN_MS && now() - lastJoinMs > REJOIN_MS) {
                    lastJoinMs = now()
                    note("Wi-Fi coba gabung")
                    wifi?.join(target)
                }
                val riders = roster.list(now(), position) { net.via(it, now()) }
                val change = watch.update(riders)
                connected = riders.count { it.lostSeconds == 0 }
                // Rider ids are random per session, so the log holds no names.
                change.gained.forEach { note("rider ${it.id % 10000} tersambung via ${it.via}") }
                change.lost.forEach { note("rider ${it.id % 10000} TERPUTUS") }
                if (change.gained.isNotEmpty()) {
                    report("") // an old connection error no longer applies
                    tones.connected(audience.muted(now()))
                }
                if (change.lost.isNotEmpty()) tones.lost(audience.muted(now()))
                if (tick % WIFI_INFO_EVERY == 0) {
                    note("rider=${net.members(now()).size} wifi=${net.wifiNeighbors(now())} suaraMasuk=${audioIn.getAndSet(0)} buang=${ble?.takeDropped()}")
                }
                publish(
                    TalkState(
                        true, code, riders, sending,
                        gps = if (share) gps.problem() else "Jarak dimatikan (nyalakan di tab Alat)",
                        host = isHost,
                        listenOnly = audience.listenOnly,
                        broadcast = if (isHost) audience.broadcast else audience.hostIsBroadcasting(now()),
                        muted = audience.muted(now()),
                        hostReachable = audience.hostReachable(now()),
                    ),
                )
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

        private fun note(line: String) {
            Log.i(TAG, line)
            EventLog.add(line)
        }

        fun stop() {
            running = false
            gps.enable(false)
            ble?.close()
            wifi?.close()
            val all = synchronized(threads) { threads.toList() }
            all.forEach { it.interrupt() }
            all.forEach { it.join(1000) }
            tones.release()
            EventLog.add("berhenti")
            releaseHeadset(applicationContext)
            wake?.release()
            wifiLock?.release()
        }
    }

    companion object {
        private const val HOST = "host"
        private const val CODE = "code"
        private const val NAME = "name"
        private const val ON = "on"
        private const val SET_AUDIENCE = "id.asep.interkom.SET_AUDIENCE"
        private const val SEND_UPDATE = "id.asep.interkom.SEND_UPDATE"

        @Volatile var active = false
            private set
        @Volatile var listener: (() -> Unit)? = null
        @Volatile var lastStatus = ""
            private set
        @Volatile var state = TalkState()
            private set

        private fun publish(next: TalkState) {
            if (next == state) return
            state = next
            listener?.invoke()
        }

        fun report(status: String) {
            Log.i(TAG, "status: $status")
            if (status.isNotEmpty()) EventLog.add("status: $status")
            lastStatus = status
            listener?.invoke()
        }

        fun start(context: Context, host: Boolean, code: String, name: String) {
            context.startForegroundService(
                Intent(context, IntercomService::class.java).putExtra(HOST, host).putExtra(CODE, code).putExtra(NAME, name),
            )
        }

        /** forHost = true toggles the host's broadcast, false this rider's listen mode. */
        fun setAudience(context: Context, forHost: Boolean, on: Boolean) {
            context.startService(
                Intent(context, IntercomService::class.java).setAction(SET_AUDIENCE).putExtra(HOST, forHost).putExtra(ON, on),
            )
        }

        fun sendUpdate(context: Context) {
            context.startService(Intent(context, IntercomService::class.java).setAction(SEND_UPDATE))
        }

        fun stop(context: Context) = context.stopService(Intent(context, IntercomService::class.java))
    }
}
