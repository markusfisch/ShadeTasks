package de.markusfisch.android.shadetasks.database

data class Task(
	val id: Long,
	val text: String,
	// The local date the task is listed from and its intervals count from,
	// as a date key (see localDate()). This is the date the task was
	// created on until its recurrence changes. It's stored as a date
	// rather than a timestamp, so the intervals don't shift when the time
	// zone changes.
	val startDate: Long,
	val done: Long?,
	val recurrence: Recurrence = Recurrence.NONE,
	val intervalStart: Long? = null,
	val completionId: Long? = null,
	val planned: Boolean = false
) {
	fun intervalStart(day: Long): Long? = recurrence.intervalStart(
		startDate, day
	)
}
