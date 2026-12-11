package cz.flos.pos.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** True while the main printer is printing the document [key] (see [PosViewModel.printing]). */
@Composable
fun isPrinting(vm: PosViewModel, key: String): Boolean {
    val printing by vm.printing.collectAsState()
    return key in printing
}

/** Small spinner shown in a print button while its document is printing. */
@Composable
fun PrintingSpinner(color: androidx.compose.ui.graphics.Color = FlosColors.GoldDeep) =
    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = color)

/**
 * A print text button that turns orange with "Tisknu…" while its document is printing; a tap then does
 * nothing, so a slow printer does not print it twice. Afterwards it prints again as usual.
 */
@Composable
fun PrintTextButton(vm: PosViewModel, key: String, label: String, onClick: () -> Unit) {
    val busy = isPrinting(vm, key)
    TextButton(
        onClick = { if (!busy) onClick() },
        colors = if (busy) ButtonDefaults.textButtonColors(contentColor = FlosColors.GoldDeep) else ButtonDefaults.textButtonColors(),
    ) {
        if (busy) PrintingSpinner() else Icon(Icons.Rounded.Print, null)
        Text(if (busy) " " + tr("Tisknu…") else label)
    }
}
