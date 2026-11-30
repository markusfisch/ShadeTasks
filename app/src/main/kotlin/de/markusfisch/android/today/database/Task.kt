package de.markusfisch.android.today.database

data class Task(
	val id: Long,
	val text: String,
	val created: Long,
	val done: Long?
)
