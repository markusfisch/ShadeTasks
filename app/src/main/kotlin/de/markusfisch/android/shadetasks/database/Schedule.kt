package de.markusfisch.android.shadetasks.database

import java.time.LocalDate
import java.time.temporal.ChronoUnit

// A recurrence that applies from a date on, until the next rule of the same
// task takes over. A repeating rule is due whole intervals away from its
// anchor, a one-time rule on its anchor only. An ending rule is never due
// and closes what the rules before it left open.
data class Rule(
	val validFrom: LocalDate,
	val anchor: LocalDate,
	val recurrence: Recurrence,
	val ends: Boolean = false
) {
	// Returns the latest due date from validFrom to the given day.
	fun lastDue(day: LocalDate): LocalDate? {
		if (ends) return null
		val interval = recurrence.days.toLong()
		val due = if (interval == 0L) {
			anchor
		} else {
			val days = ChronoUnit.DAYS.between(anchor, day)
			day.minusDays(Math.floorMod(days, interval))
		}
		return due.takeIf { it in validFrom..day }
	}
}

// Says on which dates a task is due, in the past as in the future. The
// rules must be ordered by validFrom.
class Schedule(private val rules: List<Rule>) {
	fun isDue(day: LocalDate): Boolean =
		rules.lastOrNull { it.validFrom <= day }?.lastDue(day) == day

	// Returns the latest due date on or before the given day.
	fun lastDue(day: LocalDate): LocalDate? {
		var end = day
		for (rule in rules.asReversed()) {
			if (rule.validFrom > end) continue
			rule.lastDue(end)?.let { return it }
			if (rule.ends) return null
			end = rule.validFrom.minusDays(1)
		}
		return null
	}
}
