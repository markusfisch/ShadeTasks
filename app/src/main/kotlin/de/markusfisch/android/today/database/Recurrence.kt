package de.markusfisch.android.today.database

// The order of the entries must match R.array.recurrences, which lists
// them in the editor.
enum class Recurrence(val days: Int) {
	NONE(0), DAILY(1), WEEKLY(7), EVERY_30_DAYS(30);

	fun intervalStart(created: Long, day: Long): Long? {
		if (days == 0 || day < created) return null
		return day - (day - created) % (days * DAY)
	}
}
