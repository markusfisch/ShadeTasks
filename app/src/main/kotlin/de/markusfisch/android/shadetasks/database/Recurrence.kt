package de.markusfisch.android.shadetasks.database

// The order of the entries must match R.array.recurrences, which lists
// them in the editor.
enum class Recurrence(val days: Int) {
	NONE(0), DAILY(1), WEEKLY(7), EVERY_30_DAYS(30);

	// Returns the first date after the given day that is a whole number of
	// intervals away from the due date, or null if the task doesn't repeat.
	fun next(due: Long, day: Long): Long? {
		if (days == 0) return null
		val interval = days * DAY
		return day - Math.floorMod(day - due, interval) + interval
	}
}
