package cz.flos.pos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import cz.flos.pos.print.PrinterType
import java.io.File

/** A printer the operating system knows about: a paired Bluetooth printer, a COM port or a Windows printer. */
data class PrinterDevice(val name: String, val address: String)

/**
 * Everything that differs between Android and Windows. The shared till code only talks to
 * this interface; app/ (Android) and desktop/ (Windows) each provide one implementation.
 */
interface Platform {
    /** Folder for the database, certificate and other private files. */
    val dataDir: File

    /** Printer connections offered in Settings, in display order. */
    val printerTypes: List<PrinterType>

    fun printerTypeLabel(type: PrinterType): String

    /** Short help shown under the printer list in Settings. */
    fun printerHelp(type: PrinterType): String

    /** True when the app may list and use local printers (Android asks for Bluetooth permission). */
    fun canUsePrinters(): Boolean

    /** Printers of a local [type] (BLUETOOTH or SYSTEM) that can be chosen in Settings. */
    fun localPrinters(type: PrinterType): List<PrinterDevice>

    /** Sends raw ESC/POS bytes to a local printer chosen from [localPrinters]. */
    /** [speed] multiplies the safe sending rate of Bluetooth / COM printers (1 = normal). */
    suspend fun printLocal(type: PrinterType, address: String, data: ByteArray, speed: Int = 1)

    /**
     * Opens the link to a local printer ahead of time (a screen that prints was opened), so the first
     * print does not wait for it. Android Bluetooth only; elsewhere nothing to do.
     */
    fun warmUpPrinter(type: PrinterType, address: String) {}

    /** Asks for an early retry of EET sending after a failure. */
    fun scheduleEetRetry()

    /** Returns a function that opens a file chooser; [onPicked] gets the file contents. */
    @Composable
    fun rememberFilePicker(onPicked: (ByteArray) -> Unit): () -> Unit

    /**
     * Returns a function that asks where to save a file (suggested name, contents) and writes it;
     * [onDone] gets true when the file was saved.
     */
    @Composable
    fun rememberFileSaver(mime: String, onDone: (Boolean) -> Unit): (String, ByteArray) -> Unit

    /** Opens a link in the matching app (WhatsApp, SMS, e-mail, browser); false when nothing can open it. */
    fun openUrl(url: String): Boolean

    /** Returns a function that asks for the permission needed by [canUsePrinters], then calls [onGranted]. */
    @Composable
    fun rememberPrinterPermission(onGranted: () -> Unit): () -> Unit

    /** A short sound when something new arrives (an order from a table); silent where not supported. */
    fun beep() {}

    /**
     * A loud ring for a new order that repeats until [stopAlarm] is called. [sound] is ALARM, RINGTONE or
     * BEEP; [volume] is 10–100 % of the alarm volume,
     * whatever the device's volume is. [onStoppedOutside] is called when someone stops it outside
     * the app (the button on the notification). Where not supported: one [beep].
     */
    fun startAlarm(sound: String, volume: Int, onStoppedOutside: () -> Unit) { beep() }

    fun stopAlarm() {}

    /** A soft "ding-ding" when a bank payment arrives ([volume] 0–100 %); one [beep] where not supported. */
    fun playChime(volume: Int) { beep() }

    /**
     * Shares a picture with a text (the staff rota to the WhatsApp group): Android opens the share sheet,
     * Windows saves the PNG and copies the text. False when nothing could be shared.
     */
    fun shareImage(image: androidx.compose.ui.graphics.ImageBitmap, fileName: String, text: String): Boolean = false

    /** Android: the till can keep fetching orders and ringing with the screen off (a foreground service). */
    val canWatchInBackground: Boolean get() = false

    /** Sounds the chosen ring for a few seconds, so it can be tried in the settings. */
    fun testAlarm(sound: String, volume: Int) { beep() }

    /** Returns a function that asks to show notifications (Android 13+), then calls [onDone] either way. */
    @Composable
    fun rememberNotificationPermission(onDone: () -> Unit): () -> Unit

    /** A product photo (JPEG, PNG or WebP) as an image for the screen; null where it cannot be read. */
    fun decodeImage(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? = null

    /** Version of the installed app (Android versionCode); 0 where unknown. */
    val appVersionCode: Int get() = 0
    val appVersionName: String get() = ""

    /**
     * Android: the system back gesture / button calls [onBack] while [enabled] (the screen opened last
     * wins). Windows has no back gesture: nothing happens.
     */
    @Composable
    fun BackHandler(enabled: Boolean, onBack: () -> Unit)

    /** Which app builds from the back office fit this till ("android"); null when updates come another way (Google Play, Windows). */
    val updatePlatform: String? get() = null
}

val LocalPlatform = staticCompositionLocalOf<Platform> { error("No platform") }

/** Simple string key–value storage (SharedPreferences on Android, the registry on Windows). */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(values: Map<String, String>)
}
