package cz.flos.pos.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.flos.core.StaffSchedule
import cz.flos.pos.LocalPlatform
import java.time.LocalDate

/**
 * "Rozpis směn": the week as a grid of days × people, every cell tapped to set the times. "Sdílet do
 * WhatsAppu" makes a picture of the week and opens the share sheet (pick the staff group, Send). After a
 * change, the next picture marks the changed shifts.
 */
@Composable
fun ScheduleScreen(vm: PosViewModel) {
    val schedule by vm.schedule.collectAsState()
    val settings by vm.settings.collectAsState()
    var monday by remember { mutableStateOf(StaffSchedule.monday(LocalDate.now())) }
    val extraPeople = remember { mutableStateListOf<String>() }
    val people = (vm.rotaNames() + extraPeople).distinct()
    var edit by remember { mutableStateOf<Pair<LocalDate, String>?>(null) }
    var addPerson by remember { mutableStateOf(false) }
    val changed = schedule.changedSinceShared(monday)
    val platform = LocalPlatform.current
    val measurer = rememberTextMeasurer()

    FlosBackground(Modifier.fillMaxSize(), watermark = false) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Rozpis směn"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { monday = monday.minusWeeks(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, tr("Předchozí týden")) }
                Text(weekTitle(monday), fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { monday = monday.plusWeeks(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, tr("Další týden")) }
            }
            // The grid: a row per person, a column per day.
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Spacer(Modifier.width(110.dp))
                        (0..6).forEach { i ->
                            val d = monday.plusDays(i.toLong())
                            val today = d == LocalDate.now()
                            Text(tr(StaffSchedule.DAYS[i]) + "\n${d.dayOfMonth}. ${d.monthValue}.", textAlign = TextAlign.Center,
                                fontWeight = if (today) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (today) FlosColors.Turquoise else MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(92.dp))
                        }
                    }
                    people.forEach { person ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(person, fontWeight = FontWeight.Bold, maxLines = 2, modifier = Modifier.width(110.dp))
                            (0..6).forEach { i ->
                                val d = monday.plusDays(i.toLong())
                                val s = schedule.on(d).firstOrNull { it.staff == person }
                                val isChanged = (d.toString() to person) in changed
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (s != null) FlosColors.Turquoise.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                    onClick = { edit = d to person },
                                    modifier = Modifier.width(92.dp).heightIn(min = 54.dp)
                                        .then(if (isChanged) Modifier.border(2.dp, FlosColors.GoldDeep, RoundedCornerShape(14.dp)) else Modifier),
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                                        Text(s?.let { "${it.from}\n${it.to}" } ?: "+", textAlign = TextAlign.Center,
                                            fontWeight = if (s != null) FontWeight.Bold else FontWeight.Normal,
                                            color = if (s != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { addPerson = true }) { Icon(Icons.Rounded.PersonAdd, null); Text("  " + tr("Přidat osobu")) }
                Button(onClick = {
                    val title = settings.businessName + " – " + tr("Rozpis směn") + " " + weekTitle(monday)
                    val img = renderWeek(measurer, schedule, monday, people, changed, title)
                    val text = StaffSchedule.text(schedule, monday, title) + if (changed.isNotEmpty()) "\n" + tr("Změny jsou označené zlatě.") else ""
                    if (platform.shareImage(img, "rozpis-smen-$monday.png", text)) vm.markScheduleShared(monday)
                    else vm.notify(tr("Sdílení se nepodařilo."))
                }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25A366)), shape = RoundedCornerShape(16.dp)) {
                    Icon(Icons.Rounded.Share, null); Text("  " + tr("Sdílet do WhatsAppu"), fontWeight = FontWeight.Bold)
                }
            }
            Text(
                (if (changed.isNotEmpty()) tr("Od posledního sdílení se změnilo %d směn (zlatý rámeček).", changed.size) + " " else "") +
                    tr("Otevře se nabídka sdílení: vyberte WhatsApp a skupinu obsluhy, pak Odeslat."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    edit?.let { (day, person) ->
        val s = schedule.on(day).firstOrNull { it.staff == person }
        ShiftEditDialog(day, person, s?.from.orEmpty(), s?.to.orEmpty(), s?.note.orEmpty(), onDismiss = { edit = null }) { from, to, note ->
            vm.setStaffShift(day, person, from, to, note); edit = null
        }
    }
    if (addPerson) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addPerson = false },
            title = { Text(tr("Přidat osobu")) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr("Jméno")) }) },
            confirmButton = { Button(enabled = name.isNotBlank(), onClick = { extraPeople += name.trim(); addPerson = false }) { Text(tr("Přidat")) } },
            dismissButton = { TextButton(onClick = { addPerson = false }) { Text(tr("Zrušit")) } },
        )
    }
}

private fun weekTitle(monday: LocalDate): String {
    val sun = monday.plusDays(6)
    return "${monday.dayOfMonth}. ${monday.monthValue}. – ${sun.dayOfMonth}. ${sun.monthValue}. ${sun.year}"
}

@Composable
private fun ShiftEditDialog(day: LocalDate, person: String, from0: String, to0: String, note0: String, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var from by remember { mutableStateOf(from0) }
    var to by remember { mutableStateOf(to0) }
    var note by remember { mutableStateOf(note0) }
    val f = StaffSchedule.time(from); val t = StaffSchedule.time(to)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$person · ${tr(StaffSchedule.DAYS[day.dayOfWeek.value - 1])} ${day.dayOfMonth}. ${day.monthValue}.") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Usual shifts in one tap.
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("10:00" to "16:00", "10:00" to "22:00", "11:00" to "19:00", "16:00" to "22:00", "17:00" to "23:00").forEach { (a, b) ->
                        FilterChip(selected = f == a && t == b, onClick = { from = a; to = b }, label = { Text("$a–$b") }, shape = RoundedCornerShape(50))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(from, { from = it }, singleLine = true, label = { Text(tr("Od")) }, isError = from.isNotBlank() && f == null, modifier = Modifier.weight(1f))
                    OutlinedTextField(to, { to = it }, singleLine = true, label = { Text(tr("Do")) }, isError = to.isNotBlank() && t == null, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(note, { note = it }, singleLine = true, label = { Text(tr("Poznámka")) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(enabled = f != null && t != null, onClick = { onSave(f!!, t!!, note) }) { Text(tr("Uložit")) } },
        dismissButton = {
            Row {
                if (from0.isNotBlank()) TextButton(onClick = { onSave("", "", "") }) { Text(tr("Volno"), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(tr("Zrušit")) }
            }
        },
    )
}

/** The week as a picture for WhatsApp: title, days across, a row per person, changed shifts in gold. */
private fun renderWeek(
    measurer: TextMeasurer, s: StaffSchedule, monday: LocalDate, people: List<String>,
    changed: Set<Pair<String, String>>, title: String,
): ImageBitmap {
    val nameW = 220f; val cellW = 150f; val headH = 150f; val rowH = 92f; val pad = 28f
    val shown = people.filter { p -> (0..6).any { i -> s.on(monday.plusDays(i.toLong())).any { it.staff == p } } }.ifEmpty { people }
    val w = (pad * 2 + nameW + cellW * 7).toInt()
    val h = (pad * 2 + headH + rowH * shown.size.coerceAtLeast(1) + 40f).toInt()
    val img = ImageBitmap(w, h)
    val canvas = androidx.compose.ui.graphics.Canvas(img)
    val px = Density(1f, 1f)
    CanvasDrawScope().draw(px, LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
        drawRect(Color(0xFFFBF7EE))
        drawText(measurer, title, Offset(pad, pad), TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color(0xFF123C69)))
        val top = pad + 70f
        for (i in 0..6) {
            val d = monday.plusDays(i.toLong())
            val x = pad + nameW + i * cellW
            drawText(measurer, StaffSchedule.DAYS[i] + " ${d.dayOfMonth}.${d.monthValue}.", Offset(x + 12f, top + 20f),
                TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1F4E86)))
        }
        shown.forEachIndexed { r, person ->
            val y = pad + headH + r * rowH
            drawRoundRect(if (r % 2 == 0) Color(0x14123C69) else Color.Transparent, Offset(pad, y), Size(w - 2 * pad, rowH - 6f), CornerRadius(18f))
            drawText(measurer, person, Offset(pad + 14f, y + 24f), TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B1B1F)))
            for (i in 0..6) {
                val d = monday.plusDays(i.toLong())
                val sh = s.on(d).firstOrNull { it.staff == person } ?: continue
                val x = pad + nameW + i * cellW
                val mark = (d.toString() to person) in changed
                drawRoundRect(if (mark) Color(0xFFE9B949) else Color(0x403FB8AF), Offset(x + 6f, y + 8f), Size(cellW - 12f, rowH - 22f), CornerRadius(16f))
                drawText(measurer, "${sh.from}\n${sh.to}", Offset(x + 22f, y + 14f), TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF123C69)))
            }
        }
        if (changed.isNotEmpty()) drawText(measurer, "Zlatě = změna", Offset(pad, h - pad - 24f), TextStyle(fontSize = 22.sp, color = Color(0xFFC98F2A)))
    }
    return img
}
