package cz.flos.pos.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * A newer version of the app in Google Play (the Play build only; the GitHub build keeps the updates
 * from the back office). [downloaded] = already downloaded in the background, [act] then restarts the
 * app into it; otherwise [act] starts the download.
 */
class StoreUpdate(val downloaded: Boolean, val act: () -> Unit)

/** The strip on top of every screen while a Play update waits. */
@Composable
fun StoreUpdateBanner(vm: PosViewModel) {
    val u by vm.storeUpdate.collectAsState()
    val update = u ?: return
    Surface(color = FlosColors.Lapis) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SystemUpdate, null, tint = Color.White)
            Spacer(Modifier.width(10.dp))
            Text(
                if (update.downloaded) tr("Nová verze je stažená.") else tr("Je dostupná nová verze."),
                color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
            )
            Button(onClick = update.act, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = FlosColors.LapisDeep)) {
                Text(if (update.downloaded) tr("Restartovat") else tr("Aktualizovat"), fontWeight = FontWeight.Bold)
            }
        }
    }
}
