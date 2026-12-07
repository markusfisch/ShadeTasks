package de.markusfisch.android.today.database

data class Task(
	val id: Long,
	val text: String,
	val created: Long,
	val done: Long?,
	val recurrence: Recurrence = Recurrence.NONE,
	val intervalStart: Long? = null,
	val completionId: Long? = null,
	val planned: Boolean = false
) {
	fun intervalStart(day: Long): Long? = recurrence.intervalStart(
		localDate(created), day
	)
}
