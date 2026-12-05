package cz.flos.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.fazecast.jSerialComm.SerialPort
import cz.flos.pos.Platform
import cz.flos.pos.PrinterDevice
import cz.flos.pos.print.PrinterType
import cz.flos.pos.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException
import javax.print.DocFlavor
import javax.print.PrintServiceLookup
import javax.print.SimpleDoc
import javax.print.attribute.HashPrintRequestAttributeSet

/**
 * Windows side of Flos.
 *
 * Printers:
 * - BLUETOOTH: a COM port. A Bluetooth printer paired in Windows appears as "Standard Serial over
 *   Bluetooth link (COMx)"; USB printers with a serial driver show up as COM ports as well.
 * - SYSTEM: a printer installed in Windows (USB thermal printers usually are); bytes are sent in RAW mode.
 * - NETWORK: TCP port 9100, shared with Android.
 */
class DesktopPlatform(override val dataDir: File) : Platform {
    private val mutex = Mutex()
    internal val retrySignal = Channel<Unit>(Channel.CONFLATED)

    override val printerTypes = listOf(PrinterType.SYSTEM, PrinterType.BLUETOOTH, PrinterType.NETWORK)

    override fun printerTypeLabel(type: PrinterType) = when (type) {
        PrinterType.SYSTEM -> tr("Tiskárna ve Windows")
        PrinterType.BLUETOOTH -> tr("Bluetooth / COM port")
        PrinterType.NETWORK -> tr("Wi-Fi / síť")
    }

    override fun printerHelp(type: PrinterType) = when (type) {
        PrinterType.SYSTEM -> tr("Tiskárnu nejdřív nainstalujte ve Windows (Nastavení → Bluetooth a zařízení → Tiskárny). Flos jí posílá data přímo (RAW).")
        else -> tr("Bluetooth tiskárnu spárujte ve Windows. Objeví se jako port COM (Standard Serial over Bluetooth link).")
    }

    override fun canUsePrinters() = true

    override fun localPrinters(type: PrinterType): List<PrinterDevice> = when (type) {
        PrinterType.SYSTEM -> PrintServiceLookup.lookupPrintServices(null, null).map { PrinterDevice(it.name, it.name) }
        PrinterType.BLUETOOTH -> SerialPort.getCommPorts().map { PrinterDevice(it.descriptivePortName, it.systemPortName) }
        PrinterType.NETWORK -> emptyList()
    }.sortedBy { it.name }

    override suspend fun printLocal(type: PrinterType, address: String, data: ByteArray, speed: Int) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (address.isBlank()) throw IOException(tr("Není vybrána tiskárna. Vyberte ji v Nastavení."))
            when (type) {
                PrinterType.SYSTEM -> printRaw(address, data)
                PrinterType.BLUETOOTH -> printSerial(address, data, speed)
                PrinterType.NETWORK -> error("network printers are handled by NetworkPrinter")
            }
        }
    }

    private fun printRaw(name: String, data: ByteArray) {
        val service = PrintServiceLookup.lookupPrintServices(null, null).firstOrNull { it.name == name }
            ?: throw IOException(tr("Tiskárna %s není ve Windows nainstalovaná.", name))
        service.createPrintJob().print(SimpleDoc(data, DocFlavor.BYTE_ARRAY.AUTOSENSE, null), HashPrintRequestAttributeSet())
    }

    private fun printSerial(portName: String, data: ByteArray, speed: Int) {
        val port = SerialPort.getCommPort(portName)
        port.baudRate = 9600
        port.setComPortTimeouts(SerialPort.TIMEOUT_WRITE_BLOCKING, 0, 10_000)
        if (!port.openPort(2_000)) throw IOException(tr("Port %s nelze otevřít. Je tiskárna zapnutá a spárovaná?", portName))
        try {
            var offset = 0
            while (offset < data.size) {
                val len = minOf(512, data.size - offset)
                val written = port.writeBytes(data, len, offset)
                if (written <= 0) throw IOException(tr("Tisk na port %s se nezdařil.", portName))
                offset += written
                Thread.sleep(15L / speed.coerceIn(1, 3))
            }
            Thread.sleep(400)
        } finally {
            port.closePort()
        }
    }

    override fun scheduleEetRetry() {
        retrySignal.trySend(Unit)
    }

    @Composable
    override fun rememberFilePicker(onPicked: (ByteArray) -> Unit): () -> Unit = remember(onPicked) {
        {
            val dialog = FileDialog(null as Frame?, tr("Vyberte soubor"), FileDialog.LOAD)
            dialog.isVisible = true
            val file = dialog.file?.let { File(dialog.directory, it) }
            if (file != null) runCatching { file.readBytes() }.getOrNull()?.let(onPicked)
        }
    }

    @Composable
    override fun rememberFileSaver(mime: String, onDone: (Boolean) -> Unit): (String, ByteArray) -> Unit = remember(mime, onDone) {
        { name, bytes ->
            val dialog = FileDialog(null as Frame?, tr("Uložit soubor"), FileDialog.SAVE)
            dialog.file = name
            dialog.isVisible = true
            val file = dialog.file?.let { File(dialog.directory, it) }
            onDone(file != null && runCatching { file.writeBytes(bytes) }.isSuccess)
        }
    }

    override fun decodeImage(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }.getOrNull()

    override fun shareImage(image: androidx.compose.ui.graphics.ImageBitmap, fileName: String, text: String): Boolean = runCatching {
        val dir = java.io.File(System.getProperty("user.home"), "Flos").apply { mkdirs() }
        val file = java.io.File(dir, fileName)
        javax.imageio.ImageIO.write(image.toAwtImage(), "png", file)
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
        runCatching { java.awt.Desktop.getDesktop().open(dir) }
        Unit
    }.isSuccess

    override fun beep() { runCatching { java.awt.Toolkit.getDefaultToolkit().beep() } }

    override fun playChime(volume: Int) {
        Thread {
            runCatching {
                val format = javax.sound.sampled.AudioFormat(cz.flos.core.Chime.SAMPLE_RATE.toFloat(), 16, 1, true, false)
                val line = javax.sound.sampled.AudioSystem.getSourceDataLine(format)
                val bytes = cz.flos.core.Chime.bytes(volume)
                line.open(format); line.start(); line.write(bytes, 0, bytes.size); line.drain(); line.close()
            }.onFailure { beep() }
        }.apply { isDaemon = true; name = "flos-chime"; start() }
    }

    @Volatile private var ringing: Thread? = null

    /** Windows: beeps every second until stopped (the sound of the computer's speakers). */
    override fun startAlarm(sound: String, volume: Int, onStoppedOutside: () -> Unit) {
        if (ringing?.isAlive == true) return
        ringing = Thread {
            try { while (!Thread.currentThread().isInterrupted) { beep(); Thread.sleep(1_000) } } catch (e: InterruptedException) { }
        }.apply { isDaemon = true; name = "flos-order-alarm"; start() }
    }

    override fun stopAlarm() { ringing?.interrupt(); ringing = null }

    override fun testAlarm(sound: String, volume: Int) {
        Thread { repeat(3) { beep(); Thread.sleep(1_000) } }.apply { isDaemon = true; start() }
    }

    @Composable
    override fun rememberNotificationPermission(onDone: () -> Unit): () -> Unit = onDone

    override fun openUrl(url: String): Boolean = runCatching {
        val d = java.awt.Desktop.getDesktop()
        val uri = java.net.URI(url)
        when {
            url.startsWith("mailto:") && d.isSupported(java.awt.Desktop.Action.MAIL) -> d.mail(uri)
            url.startsWith("http") && d.isSupported(java.awt.Desktop.Action.BROWSE) -> d.browse(uri)
            else -> error("Nepodporováno")
        }
    }.isSuccess

    @Composable
    override fun BackHandler(enabled: Boolean, onBack: () -> Unit) {}

    @Composable
    override fun rememberPrinterPermission(onGranted: () -> Unit): () -> Unit = onGranted
}
