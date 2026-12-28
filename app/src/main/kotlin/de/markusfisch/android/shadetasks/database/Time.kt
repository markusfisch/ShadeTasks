package de.markusfisch.android.shadetasks.database

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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

// Returns the local date at the given time.
fun localDate(time: Long): LocalDate =
	Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

// Returns the time at which the given date starts in the local time zone.
fun dayStart(date: LocalDate): Long =
	date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
