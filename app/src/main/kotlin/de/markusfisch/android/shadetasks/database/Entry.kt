package de.markusfisch.android.shadetasks.database

// A single date on which a task is due. It's open as long as done is null.
data class Entry(
	// 0 for a planned date that isn't stored yet.
	val id: Long,
	val taskId: Long,
	val text: String,
	// The local date as a date key (see localDate()).
	val due: Long,
	val done: Long? = null
)
