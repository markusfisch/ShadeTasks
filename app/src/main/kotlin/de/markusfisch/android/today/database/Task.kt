package de.markusfisch.android.today.database

data class Task(
	val id: Long,
	val text: String,
	val created: Long,
	val done: Long?,
	val recurrence: Recurrence = Recurrence.NONE,
	val startDate: Long? = null,
	val dueDate: Long? = null,
	val planned: Boolean = false,
	internal val carriedDueDate: Long? = null
)

// Returns the latest occurrence due on or before the given local date,
// or null for one-time tasks.
fun Task.dueOnOrBefore(day: Long): Long? =
	startDate?.let { recurrence.latestDue(it, day) }
