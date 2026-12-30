/*
 * MODUL: BleMesh.kt   LOKASI: link/
 * APA INI: sambungan BLE ke beberapa rider sekaligus (L2CAP).
 * CARA KERJA: setiap HP advertising (id + tanda grup) dan juga memindai. Antara dua HP, yang
 *             id-nya lebih kecil yang menyambung, supaya tidak ada sambungan ganda.
 * CATATAN: izin Bluetooth sudah diminta MainActivity sebelum service dijalankan.
 */
@file:SuppressLint("MissingPermission")

package id.asep.interkom.link

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.ParcelUuid
import id.asep.interkom.core.Framing
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

private val SERVICE: UUID = UUID.fromString("7a1c0001-9b2e-4c57-8f3a-1d6b5e2a9c41")
private val PSM: UUID = UUID.fromString("7a1c0002-9b2e-4c57-8f3a-1d6b5e2a9c41")
private const val MAX_OUTGOING = 3 // Android handles only a handful of BLE connections well
private const val SCAN_MS = 4000L
private const val SCAN_PAUSE_MS = 8000L // Android blocks apps that restart scanning too often
// Scanning shares the radio with the voice links, so it is rare and gentle once connected.
private const val LINKED_SCAN_MS = 2000L
private const val LINKED_SCAN_PAUSE_MS = 28_000L
private const val MAX_AUDIO_AGE_MS = 200L // BLE delivers in bursts
private const val AUDIO_QUEUE = 12
private const val FRAME_MS = 20L

class BleMesh(
    private val context: Context,
    private val nodeId: Int,
    private val groupTag: ByteArray,
    private val onUp: (id: String, send: (ByteArray, Boolean) -> Unit) -> Unit,
    private val onDown: (id: String) -> Unit,
    private val onData: (id: String, data: ByteArray) -> Unit,
    private val onError: (String) -> Unit,
) {
    private class Item(val data: ByteArray, val time: Long = System.nanoTime() / 1_000_000)

    private inner class Connection(val id: String, val socket: BluetoothSocket) {
        private val audio = ArrayBlockingQueue<Item>(AUDIO_QUEUE)
        private val control = ArrayBlockingQueue<Item>(30)

        fun send(data: ByteArray, isAudio: Boolean) {
            val queue = if (isAudio) audio else control
            while (!queue.offer(Item(data))) {
                queue.poll() // keep the newest
                if (isAudio) dropped.incrementAndGet()
            }
        }

        /** Runs until the connection drops. */
        fun run() {
            connections[id] = this
            onUp(id, ::send)
            val writer = thread {
                try {
                    val out = DataOutputStream(socket.outputStream)
                    while (running && connections[id] === this) {
                        control.poll()?.let { Framing.write(out, it.data) }
                        val item = audio.poll(FRAME_MS, TimeUnit.MILLISECONDS) ?: continue
                        // Stale audio is dropped, so a slow link never builds up delay.
                        if (System.nanoTime() / 1_000_000 - item.time <= MAX_AUDIO_AGE_MS) Framing.write(out, item.data)
                        else dropped.incrementAndGet()
                    }
                } catch (e: IOException) {
                    runCatching { socket.close() } // unblocks the reader below
                }
            }
            try {
                val input = DataInputStream(socket.inputStream)
                while (running) onData(id, Framing.read(input))
            } catch (e: IOException) {
                // neighbour went out of range; the scan loop finds it again
            } finally {
                connections.remove(id, this)
                onDown(id)
                runCatching { socket.close() }
                writer.join(1000)
            }
        }
    }

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val connections = ConcurrentHashMap<String, Connection>()
    private val dialing = ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var running = true
    private var server: BluetoothServerSocket? = null
    private var gattServer: BluetoothGattServer? = null
    private var advertising: AdvertiseCallback? = null
    private var incoming = 0
    private val dropped = AtomicInteger()

    /** Audio frames thrown away since the last call, for diagnostics. */
    fun takeDropped() = dropped.getAndSet(0)

    fun start() {
        thread { guarded("BLE terima") { accept() } }
        thread {
            while (running) {
                guarded("BLE cari") { scan() }
                if (running) Thread.sleep(if (connections.isEmpty()) SCAN_PAUSE_MS else LINKED_SCAN_PAUSE_MS)
            }
        }
    }

    private fun accept() {
        val listener = manager.adapter.listenUsingInsecureL2capChannel()
        server = listener
        openGattServer(listener.psm)
        while (running) {
            advertise()
            val socket = listener.accept()
            val connection = Connection("ble-in-${incoming++}", socket)
            thread { connection.run() }
        }
    }

    /** Some phones stop advertising after a connection, so it is restarted each time. */
    private fun advertise() {
        val advertiser = manager.adapter.bluetoothLeAdvertiser
            ?: return onError("HP ini tidak bisa BLE advertising")
        advertising?.let(advertiser::stopAdvertising)
        val callback = object : AdvertiseCallback() {
            override fun onStartFailure(errorCode: Int) = onError("Advertising gagal, kode $errorCode")
        }
        advertising = callback
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).setConnectable(true).build()
        val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICE)).build()
        val id = ByteBuffer.allocate(8).putInt(nodeId).put(groupTag).array()
        val response = AdvertiseData.Builder().addServiceData(ParcelUuid(SERVICE), id).build()
        advertiser.startAdvertising(settings, data, response, callback)
    }

    private fun scan() {
        val scanner = manager.adapter.bluetoothLeScanner ?: throw IOException("Bluetooth mati")
        val found = ConcurrentHashMap<Int, BluetoothDevice>()
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                val data = result.scanRecord?.getServiceData(ParcelUuid(SERVICE)) ?: return
                if (data.size != 8 || !data.copyOfRange(4, 8).contentEquals(groupTag)) return
                found[ByteBuffer.wrap(data).int] = result.device
            }
        }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(
            if (connections.isEmpty()) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_LOW_POWER,
        ).build()
        scanner.startScan(listOf(filter), settings, callback)
        try {
            Thread.sleep(if (connections.isEmpty()) SCAN_MS else LINKED_SCAN_MS)
        } finally {
            scanner.stopScan(callback)
        }
        for ((peer, device) in found) {
            val outgoing = connections.keys.count { it.startsWith("ble-out-") } + dialing.size
            // The smaller id dials, the larger one only accepts.
            if (!running || outgoing >= MAX_OUTGOING || nodeId >= peer) continue
            if (connections.containsKey("ble-out-$peer") || !dialing.add(peer)) continue
            thread {
                guarded("BLE sambung") {
                    try {
                        connect(peer, device)
                    } finally {
                        dialing.remove(peer)
                    }
                }
            }
        }
    }

    private fun openGattServer(psm: Int) {
        val value = ByteBuffer.allocate(4).putInt(psm).array()
        val callback = object : BluetoothGattServerCallback() {
            override fun onCharacteristicReadRequest(d: BluetoothDevice, id: Int, offset: Int, c: BluetoothGattCharacteristic) {
                gattServer?.sendResponse(d, id, BluetoothGatt.GATT_SUCCESS, offset, value.copyOfRange(offset, value.size))
            }
        }
        val service = BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(PSM, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ),
        )
        gattServer = manager.openGattServer(context, callback)?.apply { addService(service) }
            ?: throw IOException("GATT server gagal dibuka; matikan lalu nyalakan Bluetooth")
    }

    @Suppress("DEPRECATION")
    private fun connect(peer: Int, device: BluetoothDevice) {
        val done = CountDownLatch(1)
        var psm = 0
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
                if (state == BluetoothProfile.STATE_CONNECTED) g.discoverServices() else done.countDown()
            }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                val c = g.getService(SERVICE)?.getCharacteristic(PSM)
                if (c == null || !g.readCharacteristic(c)) done.countDown()
            }
            // Deprecated overload is the only one called on Android 10-12.
            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS && c.value?.size == 4) psm = ByteBuffer.wrap(c.value).int
                done.countDown()
            }
        }
        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        try {
            done.await(10, TimeUnit.SECONDS)
            if (psm == 0) throw IOException("rider tidak menjawab")
            val channel = device.createInsecureL2capChannel(psm)
            channel.connect()
            // The default BLE connection interval is too slow for 50 audio frames per second.
            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            Connection("ble-out-$peer", channel).run()
        } finally {
            gatt.close()
        }
    }

    private fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: InterruptedException) {
            // closing
        } catch (e: Exception) {
            if (running) onError("$what gagal: ${e.message}")
        }
    }

    fun close() {
        running = false
        advertising?.let { manager.adapter.bluetoothLeAdvertiser?.stopAdvertising(it) }
        connections.values.forEach { runCatching { it.socket.close() } }
        runCatching { server?.close() }
        runCatching { gattServer?.close() }
    }
}
