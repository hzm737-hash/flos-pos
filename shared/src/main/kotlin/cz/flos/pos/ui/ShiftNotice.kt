package cz.flos.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.flos.core.Money

/**
 * The shift is closed: a red line on every screen with a button to open it, and a big question when the app starts
 * and whenever the sale screen is opened. Selling goes on with "Později"; only a person opens the shift.
 */
@Composable
internal fun ShiftClosedNotice(vm: PosViewModel, screen: Screen) {
    val closed by vm.shiftClosed.collectAsState()
    var started by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    var ask by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(closed, screen) {
        if (closed == null) return@LaunchedEffect
        val first = !started
        started = true
        // Once per visit of the sale screen (turning the tablet is not a new visit).
        if (closed == true && screen != Screen.KITCHEN && (first || screen == Screen.SELL && asked != screen.name)) ask = true
        if (closed == false) ask = false
        asked = screen.name
    }
    if (closed != true || screen == Screen.KITCHEN) return
    Surface(color = PrintRed, contentColor = Color.White, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Směna je zavřená"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
            TextButton(onClick = { ask = true }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(tr("Otevřít směnu"), fontWeight = FontWeight.Bold) }
        }
    }
    if (ask) OpenShiftDialog(vm) { ask = false }
}

@Composable
private fun OpenShiftDialog(vm: PosViewModel, onDismiss: () -> Unit) {
    val cash by vm.cashState.collectAsState()
    var typed by remember { mutableStateOf<String?>(null) }
    val text = typed ?: if (cash.left > 0) Money.format(cash.left, "").trim() else ""
    val amount = if (text.isBlank()) 0L else Money.parse(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.LockOpen, null) },
        title = { Text(tr("Směna je zavřená")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Před prodejem otevřete směnu a zadejte drobné v pokladně."))
                OutlinedTextField(text, { typed = it }, singleLine = true, isError = amount == null || amount < 0,
                    label = { Text(tr("Počáteční stav – drobné v pokladně (Kč)")) }, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (cash.left > 0) Text(tr("Ponecháno v zásuvce z minulé směny") + ": " + Money.format(cash.left), style = MaterialTheme.typography.bodySmall)
                Text(tr("Co prodáte se zavřenou směnou, započítá se do příští směny."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = { vm.openShift(amount ?: 0); onDismiss() }, enabled = amount != null && amount >= 0, shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlosColors.Success, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(tr("Otevřít směnu"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(tr("Později")) }
            }
        },
    )
}
