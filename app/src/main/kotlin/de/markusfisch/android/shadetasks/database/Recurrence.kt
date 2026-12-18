package de.markusfisch.android.shadetasks.database

// The order of the entries must match R.array.recurrences, which lists
// them in the editor.
enum class Recurrence(val days: Int) {
	NONE(0), DAILY(1), WEEKLY(7), EVERY_30_DAYS(30);

	companion object {
		fun of(days: Int): Recurrence = entries.first { it.days == days }
	}
}
