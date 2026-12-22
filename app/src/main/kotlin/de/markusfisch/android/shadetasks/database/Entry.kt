package de.markusfisch.android.shadetasks.database

// A task that is open since its due date, or was done if done isn't null.
data class Entry(
	val taskId: Long,
	val text: String,
	// The local date as a date key (see localDate()).
	val due: Long,
	val done: Long? = null
)
