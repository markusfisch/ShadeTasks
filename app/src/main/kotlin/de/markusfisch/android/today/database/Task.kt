package de.markusfisch.android.today.database

data class Task(
	val id: Long,
	val text: String,
	val created: Long,
	val done: Long?,
	val recurrence: Recurrence = Recurrence.NONE,
	val startDate: Long? = null,
	val dueDate: Long? = null,
	val planned: Boolean = false
)
