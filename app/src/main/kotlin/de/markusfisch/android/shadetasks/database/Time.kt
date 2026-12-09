package de.markusfisch.android.shadetasks.database

import java.util.Calendar
import java.util.TimeZone

// Returns the start of the first day of the given month (0-based).
fun monthStart(year: Int, month: Int, addMonths: Int = 0): Long =
	Calendar.getInstance().run {
		clear()
		// Resolve midnight on the target date, where the offset may differ.
		set(year, month + addMonths, 1)
		timeInMillis
	}

// Returns the start of the given day (month is 0-based).
fun dayStart(year: Int, month: Int, day: Int, addDays: Int = 0): Long =
	Calendar.getInstance().run {
		clear()
		// Resolve midnight on the target date, where the offset may differ.
		set(year, month, day + addDays)
		timeInMillis
	}

// Returns when a task checked on the day ending at dayEnd was done.
// A task checked on a past day counts as done in its last second, so
// it stays on that day.
fun completionTime(dayEnd: Long, now: Long): Long =
	if (now < dayEnd) now else dayEnd - 1000L

fun dayOfMonth(timestamp: Long): Int = Calendar.getInstance().run {
	timeInMillis = timestamp
	get(Calendar.DAY_OF_MONTH)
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

internal fun localDayStart(day: Long): Long = utcCalendar().run {
	timeInMillis = day
	dayStart(
		get(Calendar.YEAR),
		get(Calendar.MONTH),
		get(Calendar.DAY_OF_MONTH)
	)
}

private fun utcCalendar() = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
