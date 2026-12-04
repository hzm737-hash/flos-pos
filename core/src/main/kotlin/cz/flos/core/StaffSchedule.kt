package cz.flos.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** One person's shift on one day: "Eva, 2026-12-07, 10:00–18:00". */
@Serializable data class StaffShift(val date: String, val staff: String, val from: String, val to: String, val note: String = "")

/**
 * The staff rota (Rozpis směn), edited by hand on the till or in the back office. [shared] keeps the
 * shifts as they were when the week was last sent to WhatsApp, so a new picture can mark what changed.
 */
@Serializable data class StaffSchedule(
    val shifts: List<StaffShift> = emptyList(),
    val shared: Map<String, List<StaffShift>> = emptyMap(),
    val updatedAt: Long = 0,
) {
    fun week(monday: LocalDate): List<StaffShift> {
        val days = (0L..6L).map { monday.plusDays(it).toString() }.toSet()
        return shifts.filter { it.date in days }.sortedWith(compareBy({ it.date }, { it.from }, { it.staff }))
    }

    fun on(day: LocalDate): List<StaffShift> = shifts.filter { it.date == day.toString() }.sortedWith(compareBy({ it.from }, { it.staff }))

    /** Adds or replaces [staff]'s shift on [date]; empty times remove it. */
    fun set(date: LocalDate, staff: String, from: String, to: String, note: String = "", now: Long): StaffSchedule {
        val rest = shifts.filterNot { it.date == date.toString() && it.staff == staff }
        val add = if (from.isBlank() || to.isBlank()) emptyList() else listOf(StaffShift(date.toString(), staff.trim(), from.trim(), to.trim(), note.trim()))
        return copy(shifts = rest + add, updatedAt = now)
    }

    /** Shifts of the week that are new or changed since it was last shared (by person and day). */
    fun changedSinceShared(monday: LocalDate): Set<Pair<String, String>> {
        val before = shared[monday.toString()] ?: return emptySet()
        val now = week(monday)
        val old = before.associateBy { it.date to it.staff }
        val new = now.associateBy { it.date to it.staff }
        return (old.keys + new.keys).filter { old[it] != new[it] }.toSet()
    }

    fun markShared(monday: LocalDate, now: Long): StaffSchedule =
        copy(shared = (shared + (monday.toString() to week(monday))).filterKeys { it >= monday.minusWeeks(8).toString() }, updatedAt = now)

    /** Weeks older than ten weeks are dropped, so the setting stays small enough to sync. */
    fun pruned(today: LocalDate): StaffSchedule = copy(shifts = shifts.filter { it.date >= today.minusWeeks(10).toString() })

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        fun parse(text: String?): StaffSchedule = text?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: StaffSchedule()
        fun encode(s: StaffSchedule): String = json.encodeToString(serializer(), s)
        fun monday(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        private val TIME = Regex("""^([01]?\d|2[0-3])[:.]([0-5]\d)$""")
        /** "9:30", "09.30" → "09:30"; null when it is not a time. */
        fun time(text: String): String? = TIME.find(text.trim())?.let { "%02d:%s".format(it.groupValues[1].toInt(), it.groupValues[2]) }
        /** Short Czech day names, Monday first. */
        val DAYS = listOf("Po", "Út", "St", "Čt", "Pá", "So", "Ne")
        /** The week as text, for a message under the picture. */
        fun text(s: StaffSchedule, monday: LocalDate, title: String): String = buildString {
            appendLine(title)
            for (i in 0..6) {
                val d = monday.plusDays(i.toLong())
                val day = s.on(d)
                append(DAYS[i]).append(' ').append(d.dayOfMonth).append('.').append(d.monthValue).append(".: ")
                appendLine(if (day.isEmpty()) "–" else day.joinToString(", ") { "${it.staff} ${it.from}–${it.to}" })
            }
        }.trimEnd()
    }
}
