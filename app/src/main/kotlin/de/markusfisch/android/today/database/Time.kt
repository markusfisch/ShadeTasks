package de.markusfisch.android.today.database

import java.util.Calendar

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
