package de.markusfisch.android.shadetasks.database

data class Task(
	val id: Long,
	val text: String,
	val recurrence: Recurrence = Recurrence.NONE
)
