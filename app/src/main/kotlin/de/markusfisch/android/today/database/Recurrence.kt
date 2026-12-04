package de.markusfisch.android.today.database

import java.util.Calendar
import java.util.TimeZone

enum class Recurrence {
	NONE, DAILY, WEEKLY, MONTHLY;

	fun latestDue(start: Long, day: Long): Long? {
		if (day < start) return null
		return when (this) {
			NONE -> null
			DAILY -> day
			WEEKLY -> day - (day - start) % WEEK
			MONTHLY -> {
				val anchor = utcCalendar(start).get(Calendar.DAY_OF_MONTH)
				val month = utcCalendar(day)
				month.set(Calendar.DAY_OF_MONTH, 1)
				val due = month.dueInMonth(anchor)
				if (due <= day) due else {
					month.add(Calendar.MONTH, -1)
					month.dueInMonth(anchor)
				}
			}
		}
	}

	companion object {
		private const val WEEK = 7L * 24 * 60 * 60 * 1000
	}
}

// Encode a local calendar date as UTC midnight so its identity survives
// daylight saving changes and trips to other time zones.
fun localDate(time: Long): Long {
	val local = Calendar.getInstance().apply { timeInMillis = time }
	return localDate(
		local.get(Calendar.YEAR),
		local.get(Calendar.MONTH),
		local.get(Calendar.DAY_OF_MONTH)
	)
}

fun localDate(year: Int, month: Int, day: Int): Long = utcCalendar(0).run {
	clear()
	set(year, month, day)
	timeInMillis
}

private fun utcCalendar(time: Long) =
	Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = time }

private fun Calendar.dueInMonth(anchor: Int): Long {
	set(Calendar.DAY_OF_MONTH, anchor.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH)))
	return timeInMillis
}
