package cz.flos.pos

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import cz.flos.pos.eet.EetRetryWorker
import cz.flos.pos.print.BluetoothPrinter
import cz.flos.pos.print.PrinterType
import cz.flos.pos.ui.tr
import java.io.File

class AndroidPlatform(private val context: Context) : Platform {
    private val bluetooth = BluetoothPrinter(context)

    override val dataDir: File get() = context.filesDir
    override val printerTypes = listOf(PrinterType.BLUETOOTH, PrinterType.NETWORK)

    override fun printerTypeLabel(type: PrinterType) = when (type) {
        PrinterType.BLUETOOTH -> tr("Bluetooth")
        PrinterType.NETWORK -> tr("Wi-Fi / síť")
        PrinterType.SYSTEM -> tr("Systémová tiskárna")
    }

    override fun printerHelp(type: PrinterType) =
        tr("Tiskárnu nejdřív spárujte v nastavení Bluetooth v Androidu, potom ji zde vyberte.")

    override fun canUsePrinters() = bluetooth.hasPermission()

    override fun localPrinters(type: PrinterType): List<PrinterDevice> =
        bluetooth.pairedDevices().map { PrinterDevice(it.name, it.address) }

    override suspend fun printLocal(type: PrinterType, address: String, data: ByteArray, speed: Int) = bluetooth.print(address, data, speed)

    override fun warmUpPrinter(type: PrinterType, address: String) {
        if (type == PrinterType.BLUETOOTH && address.isNotBlank()) bluetooth.warmUp(address)
    }

    override fun scheduleEetRetry() = EetRetryWorker.scheduleSoon(context)

    @Composable
    override fun rememberFilePicker(onPicked: (ByteArray) -> Unit): () -> Unit {
        val ctx = LocalContext.current
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            // A file the system cannot open (removed, no permission) is ignored instead of crashing.
            if (uri != null) runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()?.let(onPicked)
        }
        return { runCatching { launcher.launch(arrayOf("application/x-pkcs12", "application/octet-stream", "*/*")) } }
    }

    @Composable
    override fun rememberFileSaver(mime: String, onDone: (Boolean) -> Unit): (String, ByteArray) -> Unit {
        val ctx = LocalContext.current
        val pending = remember { arrayOfNulls<ByteArray>(1) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
            val bytes = pending[0]
            pending[0] = null
            if (uri == null || bytes == null) { onDone(false); return@rememberLauncherForActivityResult }
            val ok = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null }.getOrDefault(false)
            onDone(ok)
        }
        return { name, bytes -> pending[0] = bytes; if (runCatching { launcher.launch(name) }.isFailure) { pending[0] = null; onDone(false) } }
    }

    override fun decodeImage(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        // Tiles are small: decode at most about 400 px wide to save memory.
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 400) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?.asImageBitmap()
    }.getOrNull()

    override fun beep() {
        runCatching {
            val tone = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 100)
            tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 600)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tone.release() }, 1_000)
        }
    }

    /** The payment chime through the notification sound channel, so it follows the device's notification volume. */
    override fun playChime(volume: Int) {
        Thread {
            runCatching {
                val pcm = cz.flos.core.Chime.pcm(volume)
                val attrs = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                val format = android.media.AudioFormat.Builder().setSampleRate(cz.flos.core.Chime.SAMPLE_RATE)
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build()
                val track = android.media.AudioTrack(attrs, format, pcm.size * 2, android.media.AudioTrack.MODE_STATIC,
                    android.media.AudioManager.AUDIO_SESSION_ID_GENERATE)
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(1_500)
                track.release()
            }.onFailure { beep() }
        }.apply { isDaemon = true; name = "flos-chime"; start() }
    }

    override fun startAlarm(sound: String, volume: Int, onStoppedOutside: () -> Unit) {
        cz.flos.pos.orders.OrderAlarm.onStoppedOutside = onStoppedOutside
        cz.flos.pos.orders.OrderAlarm.start(context, sound, volume)
    }

    override val canWatchInBackground: Boolean get() = true

    override fun stopAlarm() { cz.flos.pos.orders.OrderAlarm.stop(context) }

    override fun testAlarm(sound: String, volume: Int) = cz.flos.pos.orders.OrderAlarm.test(context, sound, volume)

    @Composable
    override fun rememberNotificationPermission(onDone: () -> Unit): () -> Unit {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onDone() }
        return {
            if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) runCatching { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }.onFailure { onDone() }
            else onDone()
        }
    }

    private val packageInfo by lazy { runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull() }

    override val appVersionCode: Int get() = packageInfo?.let {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode.toInt() else @Suppress("DEPRECATION") it.versionCode
    } ?: 0

    override val appVersionName: String get() = packageInfo?.versionName.orEmpty()

    /** An app installed from Google Play gets its updates from Play only. */
    override val updatePlatform: String? get() {
        if (BuildConfig.PLAY_STORE) return null
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(context.packageName)
        }.getOrNull()
        return if (installer == "com.android.vending") null else "android"
    }

    override fun shareImage(image: androidx.compose.ui.graphics.ImageBitmap, fileName: String, text: String): Boolean = runCatching {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, fileName)
        file.outputStream().use { image.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".share", file)
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(android.content.Intent.EXTRA_STREAM, uri)
            putExtra(android.content.Intent.EXTRA_TEXT, text)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.isSuccess

    override fun openUrl(url: String): Boolean = runCatching {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    @Composable
    override fun BackHandler(enabled: Boolean, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

    @Composable
    override fun rememberPrinterPermission(onGranted: () -> Unit): () -> Unit {
        // Both "Nearby devices" permissions in one prompt; the printer is usable as soon as "connect" is allowed.
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.BLUETOOTH_CONNECT] == true || bluetooth.hasPermission()) onGranted()
        }
        return {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !bluetooth.hasPermission()) {
                launcher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
            } else onGranted()
        }
    }
}
