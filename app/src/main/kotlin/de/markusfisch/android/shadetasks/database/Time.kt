package de.markusfisch.android.shadetasks.database

import java.util.Calendar
import java.util.TimeZone

// Returns the start of the first day of the given month (0-based).
fun monthStart(year: Int, month: Int): Long = Calendar.getInstance().run {
	clear()
	set(year, month, 1)
	timeInMillis
}

// A task is a short line of text. Longer input, like a pasted document,
// is cut off.
const val MAX_TASK_TEXT_LENGTH = 500

fun normalizeTaskText(text: CharSequence?): String? {
	var normalized = text?.toString()?.trim() ?: return null
	if (normalized.length > MAX_TASK_TEXT_LENGTH) {
		normalized = normalized.take(MAX_TASK_TEXT_LENGTH)
		// Don't leave half of a surrogate pair behind.
		if (normalized.last().isHighSurrogate()) {
			normalized = normalized.dropLast(1)
		}
		normalized = normalized.trimEnd()
	}
	return normalized.takeIf { it.isNotEmpty() }
}

// Use UTC midnight as a calendar-day key so interval arithmetic uses
// whole days.
internal const val DAY = 24 * 60 * 60 * 1000L

fun localDate(time: Long): Long = Calendar.getInstance().run {
	timeInMillis = time
	localDate(
		get(Calendar.YEAR),
		get(Calendar.MONTH),
		get(Calendar.DAY_OF_MONTH)
	)
}

fun localDate(year: Int, month: Int, day: Int): Long = utcCalendar().run {
	clear()
	set(year, month, day)
	timeInMillis
}

// Returns the time at which the given date starts in the local time zone.
fun dayStart(date: Long): Long {
	val utc = utcCalendar().apply { timeInMillis = date }
	return Calendar.getInstance().run {
		clear()
		set(
			utc.get(Calendar.YEAR),
			utc.get(Calendar.MONTH),
			utc.get(Calendar.DAY_OF_MONTH)
		)
		timeInMillis
	}
}

internal const val UTC = "UTC"

private fun utcCalendar() = Calendar.getInstance(TimeZone.getTimeZone(UTC))
