/*
 * MODUL: BleLink.kt   LOKASI: link/
 * APA INI: link BLE antar-HP: cari pasangan lalu buka kanal L2CAP.
 * CARA KERJA: host advertising + memberi nomor PSM lewat GATT; client scan, baca PSM, sambung.
 *             Kalau putus, keduanya mengulang sendiri.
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

private val SERVICE: UUID = UUID.fromString("7a1c0001-9b2e-4c57-8f3a-1d6b5e2a9c41")
private val PSM: UUID = UUID.fromString("7a1c0002-9b2e-4c57-8f3a-1d6b5e2a9c41")
private const val MAX_AUDIO_AGE_MS = 100L
private const val AUDIO_QUEUE = 8
private const val FRAME_MS = 20L
private const val RETRY_MS = 2000L

class BleLink(
    private val context: Context,
    private val onData: (ByteArray) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    private class Item(val data: ByteArray, val time: Long = System.nanoTime() / 1_000_000)

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val audio = ArrayBlockingQueue<Item>(AUDIO_QUEUE)
    private val control = ArrayBlockingQueue<Item>(20)
    private val dropped = AtomicInteger()
    @Volatile private var running = true
    @Volatile private var socket: BluetoothSocket? = null
    private var server: BluetoothServerSocket? = null
    private var gattServer: BluetoothGattServer? = null

    /** Stale audio is dropped instead of queued, so a slow link never builds up delay. */
    fun send(data: ByteArray, isAudio: Boolean) {
        if (socket == null) return
        val queue = if (isAudio) audio else control
        while (!queue.offer(Item(data))) {
            queue.poll() // keep the newest
            if (isAudio) dropped.incrementAndGet()
        }
    }

    /** Audio frames thrown away since the last call, for diagnostics. */
    fun takeDropped() = dropped.getAndSet(0)

    fun startHost() = thread {
        guarded("BLE host") {
            val adapter = manager.adapter
            val listener = adapter.listenUsingInsecureL2capChannel()
            server = listener
            openGattServer(listener.psm)
            val advertiser = adapter.bluetoothLeAdvertiser
                ?: throw IOException("HP ini tidak bisa BLE advertising; tukar peran host/gabung")
            val callback = object : AdvertiseCallback() {
                override fun onStartFailure(errorCode: Int) = onStatus("Advertising gagal, kode $errorCode")
            }
            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).setConnectable(true).build()
            val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICE)).build()
            try {
                while (running) {
                    advertiser.startAdvertising(settings, data, callback)
                    onStatus("BLE: menunggu HP pasangan")
                    val client = listener.accept()
                    advertiser.stopAdvertising(callback)
                    serve(client)
                }
            } finally {
                advertiser.stopAdvertising(callback)
            }
        }
    }

    fun startClient() = thread {
        while (running) {
            guarded("BLE") {
                onStatus("BLE: mencari host")
                val device = scan() ?: return@guarded
                connect(device)
            }
            if (running) Thread.sleep(RETRY_MS)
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

    private fun scan(): BluetoothDevice? {
        val scanner = manager.adapter.bluetoothLeScanner ?: throw IOException("Bluetooth mati")
        val found = CountDownLatch(1)
        var device: BluetoothDevice? = null
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                device = result.device
                found.countDown()
            }
        }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(listOf(filter), settings, callback)
        found.await(10, TimeUnit.SECONDS)
        scanner.stopScan(callback)
        return device
    }

    @Suppress("DEPRECATION")
    private fun connect(device: BluetoothDevice) {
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
            if (psm == 0) throw IOException("Nomor PSM host tidak terbaca")
            val channel = device.createInsecureL2capChannel(psm)
            channel.connect()
            // The default BLE connection interval is too slow for 50 audio frames per second.
            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            serve(channel)
        } finally {
            gatt.close()
        }
    }

    /** Runs one connection until it drops. */
    private fun serve(connected: BluetoothSocket) {
        audio.clear()
        control.clear()
        socket = connected
        onStatus("BLE: tersambung")
        val writer = thread {
            try {
                val out = DataOutputStream(connected.outputStream)
                while (running && socket === connected) {
                    control.poll()?.let { Framing.write(out, it.data) }
                    val item = audio.poll(FRAME_MS, TimeUnit.MILLISECONDS) ?: continue
                    if (System.nanoTime() / 1_000_000 - item.time > MAX_AUDIO_AGE_MS) dropped.incrementAndGet()
                    else Framing.write(out, item.data)
                }
            } catch (e: IOException) {
                runCatching { connected.close() } // unblocks the reader below
            }
        }
        try {
            val input = DataInputStream(connected.inputStream)
            while (running) onData(Framing.read(input))
        } catch (e: IOException) {
            if (running) onStatus("BLE: putus, menyambung ulang")
        } finally {
            socket = null
            runCatching { connected.close() }
            writer.join(1000)
        }
    }

    private fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            if (running) onStatus("$what gagal: ${e.message}")
        }
    }

    fun close() {
        running = false
        runCatching { socket?.close() }
        runCatching { server?.close() }
        runCatching { gattServer?.close() }
    }
}
