package de.markusfisch.android.shadetasks.database

// A recurrence that applies from a date on, until the next rule of the same
// task takes over. A repeating rule is due whole intervals away from its
// anchor, a one-time rule on its anchor only. An ending rule is never due
// and closes what the rules before it left open.
data class Rule(
	val validFrom: Long,
	val anchor: Long,
	val recurrence: Recurrence,
	val ends: Boolean = false
) {
	// Returns the latest due date from validFrom to the given day.
	fun lastDue(day: Long): Long? {
		if (ends) return null
		val interval = recurrence.days * DAY
		val due = if (interval == 0L) {
			anchor
		} else {
			day - Math.floorMod(day - anchor, interval)
		}
		return due.takeIf { it in validFrom..day }
	}
}

// Says on which dates a task is due, in the past as in the future. The
// rules must be ordered by validFrom.
class Schedule(private val rules: List<Rule>) {
	fun isDue(day: Long): Boolean =
		rules.lastOrNull { it.validFrom <= day }?.lastDue(day) == day

	// Returns the latest due date on or before the given day.
	fun lastDue(day: Long): Long? {
		var end = day
		for (rule in rules.asReversed()) {
			if (rule.validFrom > end) continue
			rule.lastDue(end)?.let { return it }
			if (rule.ends) return null
			end = rule.validFrom - DAY
		}
		return null
	}
}
