package de.markusfisch.android.today.database

import java.util.Calendar

// Returns the start of the local calendar day that contains timestamp.
fun dayStart(timestamp: Long, addDays: Int = 0): Long =
	Calendar.getInstance().run {
		timeInMillis = timestamp
		set(Calendar.HOUR_OF_DAY, 0)
		set(Calendar.MINUTE, 0)
		set(Calendar.SECOND, 0)
		set(Calendar.MILLISECOND, 0)
		if (addDays != 0) {
			add(Calendar.DAY_OF_MONTH, addDays)
		}
		timeInMillis
	}

// Returns the start of the first day of the given month (0-based).
fun monthStart(year: Int, month: Int, addMonths: Int = 0): Long =
	Calendar.getInstance().run {
		clear()
		set(year, month, 1)
		if (addMonths != 0) {
			add(Calendar.MONTH, addMonths)
		}
		timeInMillis
	}

fun dayOfMonth(timestamp: Long): Int = Calendar.getInstance().run {
	timeInMillis = timestamp
	get(Calendar.DAY_OF_MONTH)
}

fun normalizeTaskText(text: CharSequence?): String? =
	text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
