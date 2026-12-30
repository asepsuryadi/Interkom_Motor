/*
 * MODUL: WifiLink.kt   LOKASI: link/
 * APA INI: link Wi-Fi Direct + UDP untuk jalur suara utama.
 * CARA KERJA: host membuat grup dengan nama/passphrase acak; client bergabung memakai kredensial
 *             yang dikirim lewat BLE. Host selalu beralamat 192.168.49.1 (aturan Wi-Fi Direct Android).
 */
@file:SuppressLint("MissingPermission")

package id.asep.interkom.link

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.security.SecureRandom
import kotlin.concurrent.thread

private const val PORT = 47015
private const val HOST_IP = "192.168.49.1"

class WifiLink(
    context: Context,
    private val isHost: Boolean,
    /** Return true only for authentic packets; the host then replies to that address. */
    private val onData: (ByteArray) -> Boolean,
    private val onStatus: (String) -> Unit,
) {
    private val manager = context.getSystemService(WifiP2pManager::class.java)
    private val channel = manager?.initialize(context, Looper.getMainLooper(), null)
    private val socket = DatagramSocket(PORT)
    @Volatile private var peer: InetSocketAddress? = if (isHost) null else InetSocketAddress(HOST_IP, PORT)
    @Volatile private var running = true

    /** Address of the other phone, once known. */
    val peerAddress get() = peer?.address

    /** "name\npassphrase", non-null once the host group exists. */
    @Volatile var credentials: String? = null
        private set

    init {
        thread {
            val buffer = ByteArray(2048)
            while (running) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    if (onData(buffer.copyOf(packet.length)) && isHost) peer = packet.socketAddress as InetSocketAddress
                } catch (e: IOException) {
                    if (running) Thread.sleep(200)
                }
            }
        }
    }

    fun send(data: ByteArray) {
        val to = peer ?: return
        try {
            socket.send(DatagramPacket(data, data.size, to))
        } catch (e: IOException) {
            // Expected while the group is not formed yet; BLE carries the audio meanwhile.
        }
    }

    fun createGroup() {
        val (m, c) = available() ?: return
        val random = SecureRandom()
        fun pick(n: Int) = String(CharArray(n) { ALPHABET[random.nextInt(ALPHABET.length)] })
        val name = "DIRECT-${pick(2)}-Interkom"
        val pass = pick(16)
        // Remove a group left over from a previous run; creating fails while one exists.
        m.removeGroup(c, action("") { m.createGroup(c, config(name, pass), action("Grup Wi-Fi") {
            credentials = "$name\n$pass"
            onStatus("Wi-Fi: grup siap")
        }) })
    }

    fun join(info: String) {
        val (m, c) = available() ?: return
        val parts = info.split("\n")
        if (parts.size != 2) return
        onStatus("Wi-Fi: bergabung")
        m.connect(c, config(parts[0], parts[1]), action("Gabung Wi-Fi") {})
    }

    private fun available(): Pair<WifiP2pManager, WifiP2pManager.Channel>? {
        val m = manager
        val c = channel
        if (m == null || c == null) {
            onStatus("HP ini tidak mendukung Wi-Fi Direct, suara lewat BLE saja")
            return null
        }
        return m to c
    }

    private fun config(name: String, pass: String) =
        WifiP2pConfig.Builder().setNetworkName(name).setPassphrase(pass).build()

    private fun action(what: String, then: () -> Unit) = object : WifiP2pManager.ActionListener {
        override fun onSuccess() = then()
        override fun onFailure(reason: Int) {
            if (what.isEmpty()) then() // nothing to remove is fine
            else onStatus("$what gagal (kode $reason); pastikan Wi-Fi menyala")
        }
    }

    fun close() {
        running = false
        socket.close()
        val m = manager ?: return
        val c = channel ?: return
        m.cancelConnect(c, null)
        m.removeGroup(c, null)
        c.close()
    }

    private companion object {
        const val ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
    }
}
