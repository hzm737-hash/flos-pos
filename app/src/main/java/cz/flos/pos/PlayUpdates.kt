package cz.flos.pos

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import cz.flos.pos.ui.StoreUpdate

/**
 * Google Play in-app updates for the Play build. On every return to the app it asks Play for a newer
 * version. Normal updates download in the background after a tap on "Aktualizovat" and install on
 * "Restartovat" (flexible). An update published with priority 4–5 (critical) opens Play's full-screen
 * update at once (immediate). [show] puts the strip on screen, or removes it with null.
 */
class PlayUpdates(private val activity: ComponentActivity, private val show: (StoreUpdate?) -> Unit) {
    private val manager = AppUpdateManagerFactory.create(activity)
    // Registered while the activity is created, as Android requires; the result itself needs no handling.
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { }

    private val listener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) show(StoreUpdate(downloaded = true) { manager.completeUpdate() })
    }

    init { manager.registerListener(listener) }

    fun check() {
        manager.appUpdateInfo.addOnSuccessListener { info ->
            when {
                info.installStatus() == InstallStatus.DOWNLOADED ->
                    show(StoreUpdate(downloaded = true) { manager.completeUpdate() })
                // Downloading in the background after "Aktualizovat": wait for DOWNLOADED.
                info.installStatus() == InstallStatus.DOWNLOADING || info.installStatus() == InstallStatus.PENDING -> show(null)
                // A critical update that was started and left: back to it.
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> start(info, AppUpdateType.IMMEDIATE)
                info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE -> {
                    val critical = info.updatePriority() >= 4 && info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
                    when {
                        critical -> start(info, AppUpdateType.IMMEDIATE)
                        info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> show(StoreUpdate(downloaded = false) { show(null); start(info, AppUpdateType.FLEXIBLE) })
                        info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> show(StoreUpdate(downloaded = false) { start(info, AppUpdateType.IMMEDIATE) })
                    }
                }
                else -> show(null)
            }
        }
        // No Play Store on the device, or no connection: nothing to show.
    }

    private fun start(info: AppUpdateInfo, type: Int) {
        runCatching { manager.startUpdateFlowForResult(info, launcher, AppUpdateOptions.newBuilder(type).build()) }
    }

    fun close() = manager.unregisterListener(listener)
}
