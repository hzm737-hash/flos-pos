package cz.flos.pos.print

import cz.flos.pos.ui.tr
import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

data class PairedPrinter(val name: String, val address: String)

/**
 * Sends ESC/POS bytes to a paired Bluetooth thermal printer over the classic Serial Port Profile.
 * Pair the printer in Android's Bluetooth settings first, then pick it in Flos settings.
 */
class BluetoothPrinter(private val context: Context) {

    private val mutex = Mutex()
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Connecting to a paired printer; enough to list and use it. */
    private fun canConnect(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || granted(Manifest.permission.BLUETOOTH_CONNECT)

    /** Both "Nearby devices" permissions (Android 12+), so nothing in the Bluetooth stack is refused while printing. */
    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || (canConnect() && granted(Manifest.permission.BLUETOOTH_SCAN))

    fun isBluetoothOn(): Boolean = adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun pairedDevices(): List<PairedPrinter> {
        if (!canConnect()) return emptyList()
        return adapter?.bondedDevices.orEmpty()
            .map { PairedPrinter(it.name ?: it.address, it.address) }
            .sortedBy { it.name }
    }

    /**
     * The link to the printer stays open for a while after a print (and is opened early by [warmUp] when a
     * screen that prints is opened): connecting takes 1–3 s, which made every print feel slow.
     * Only while [mutex] is held: [socket], [socketAddress].
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: BluetoothSocket? = null
    private var socketAddress: String? = null
    private var closeJob: Job? = null

    /** Connects in the background so the next print starts at once; a printer that is off is simply not reached. */
    fun warmUp(address: String) {
        scope.launch { runCatching { mutex.withLock { link(address) } } }
    }

    @SuppressLint("MissingPermission")
    /** [speed] 1–3 multiplies the sending rate (shorter pauses between chunks). */
    suspend fun print(address: String, data: ByteArray, speed: Int = 1) = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                try {
                    send(link(address), data, speed)
                } catch (e: StaleLink) {
                    // The kept link died meanwhile (printer switched off and on, out of range): nothing was
                    // printed, so once more on a fresh link.
                    closeLink()
                    send(link(address), data, speed)
                }
            } catch (e: IOException) {
                closeLink()
                throw (e as? StaleLink)?.cause ?: e
            }
            keepOpen()
        }
    }

    /** The open link to [address], or a new one. Holds [mutex]. */
    @SuppressLint("MissingPermission")
    private suspend fun link(address: String): BluetoothSocket {
        socket?.let { if (socketAddress == address && it.isConnected) { keepOpen(); return it } }
        closeLink()
        if (address.isBlank()) throw IOException(tr("Není vybrána tiskárna. Vyberte ji v Nastavení."))
        if (!canConnect()) throw IOException(tr("Aplikace nemá oprávnění k Bluetooth."))
        val bt = adapter ?: throw IOException(tr("Zařízení nemá Bluetooth."))
        if (!bt.isEnabled) throw IOException(tr("Bluetooth je vypnutý."))
        val device = bt.getRemoteDevice(address)
        // Flos never scans for devices, so there is normally no discovery to stop. Android 12+
        // needs the separate "scan" permission for cancelDiscovery(); without it, skip the call
        // instead of failing the print.
        val mayCancelDiscovery = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        if (mayCancelDiscovery) runCatching { if (bt.isDiscovering) bt.cancelDiscovery() }
        val fresh = device.createRfcommSocketToServiceRecord(SPP_UUID)
        try {
            fresh.connect()
        } catch (e: SecurityException) {
            runCatching { fresh.close() }
            // Some Android versions stop discovery inside connect(), which needs the scan permission.
            throw IOException(tr("Povolte aplikaci Flos „Zařízení v okolí“: Nastavení → Zkušební tisk, nebo v Androidu Aplikace → Flos → Oprávnění."), e)
        } catch (e: IOException) {
            runCatching { fresh.close() }
            throw e
        }
        // Some printers lose the first bytes sent right after the link opens.
        delay(200)
        socket = fresh
        socketAddress = address
        keepOpen()
        return fresh
    }

    /**
     * Small chunks with pauses: the printer prints slower than Bluetooth sends, and a cheap printer
     * whose buffer overflows drops bytes, so a QR code turns into rows of random characters.
     * Fails with [StaleLink] when not even the first chunk could be sent.
     */
    private suspend fun send(link: BluetoothSocket, data: ByteArray, speed: Int) {
        val out = try { link.outputStream } catch (e: IOException) { throw StaleLink(e) }
        var offset = 0
        while (offset < data.size) {
            val len = minOf(CHUNK, data.size - offset)
            try {
                out.write(data, offset, len)
                out.flush()
            } catch (e: IOException) {
                if (offset == 0) throw StaleLink(e) else throw e
            }
            offset += len
            delay(PAUSE_MS / speed.coerceIn(1, 3))
        }
    }

    /** Closes the link after [IDLE_MS] without printing, so the printer is free for other devices. Holds [mutex]. */
    private fun keepOpen() {
        closeJob?.cancel()
        closeJob = scope.launch {
            delay(IDLE_MS)
            mutex.withLock { closeLink() }
        }
    }

    private fun closeLink() {
        runCatching { socket?.close() }
        socket = null
        socketAddress = null
    }

    private class StaleLink(cause: IOException) : IOException(cause.message, cause)

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val CHUNK = 192
        /** About 6 KB a second at normal speed, below what a 58 or 80 mm thermal printer prints; ×2 and ×3 shorten the pause. */
        private const val PAUSE_MS = 30L
        /** How long the link stays open after the last print or after the screen that prints was opened. */
        private const val IDLE_MS = 60_000L
    }
}
