package cz.flos.pos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.flos.core.Money
import kotlinx.coroutines.delay

/**
 * The big green "Platba přijata 440 Kč" when the bank confirms a QR payment. Shown on top of every
 * screen and inside the payment dialog; goes away by itself after a few seconds or on a tap.
 */
@Composable
fun PaymentArrivedBanner(vm: PosViewModel, modifier: Modifier = Modifier) {
    val arrived by vm.paymentArrived.collectAsState()
    LaunchedEffect(arrived?.at) {
        if (arrived != null) { delay(10_000); vm.dismissPaymentArrived() }
    }
    AnimatedVisibility(arrived != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically(), modifier = modifier) {
        val a = arrived ?: return@AnimatedVisibility
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp))
                .background(FlosColors.Success).clickable { vm.dismissPaymentArrived() }.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Rounded.CheckCircle, null, tint = Color.White, modifier = Modifier.size(40.dp))
            Column {
                Text(tr("Platba přijata %s", Money.format(a.amount)), color = Color.White,
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(tr("Účtenka %s", a.number), color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
