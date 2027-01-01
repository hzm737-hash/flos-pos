package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal val PrintRed = Color(0xFFC62828)
internal val PrintBlue = Color(0xFF1565C0)

/**
 * The two answers wherever the app asks about printing: "Tisknout" red, "Netisknout" blue, same size and shape.
 * [onBack] adds the third button under them ("Zpět": nothing is printed or saved, one step back).
 */
@Composable
internal fun PrintButtons(
    onPrint: () -> Unit,
    onSkip: () -> Unit,
    onBack: (() -> Unit)? = null,
    enabled: Boolean = true,
    printLabel: String = tr("Tisknout"),
    skipLabel: String = tr("Netisknout"),
    backLabel: String = tr("Zpět"),
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(Triple(printLabel, PrintRed, onPrint), Triple(skipLabel, PrintBlue, onSkip)).forEach { (label, color, action) ->
                Button(
                    onClick = action, enabled = enabled, shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2) }
            }
        }
        if (onBack != null) TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(backLabel) }
    }
}
