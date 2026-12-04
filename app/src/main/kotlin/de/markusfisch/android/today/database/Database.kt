package de.markusfisch.android.today.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Database(context: Context) {
	private val db: SQLiteDatabase = OpenHelper(context).writableDatabase

	fun insertTask(
		text: String,
		now: Long = System.currentTimeMillis(),
		recurrence: Recurrence = Recurrence.NONE
	): Long = db.insert(TASKS, null, ContentValues().apply {
		put(TASKS_TEXT, text)
		put(TASKS_CREATED, now)
		putRecurrence(recurrence, localDate(now))
	})

	fun updateTask(
		id: Long,
		text: String,
		recurrence: Recurrence,
		now: Long = System.currentTimeMillis()
	): Boolean {
		db.beginTransaction()
		try {
			val task = getTask(id) ?: return false
			val values = ContentValues().apply {
				put(TASKS_TEXT, text)
				if (task.recurrence != recurrence) {
					// Keep the original anchor date so switching between
					// recurrences doesn't move the task to another day.
					putRecurrence(recurrence, task.startDate ?: localDate(now))
					if (task.recurrence == Recurrence.NONE) {
						val carriedDue = task.carriedDueDate
						if (carriedDue != null && task.done != null) {
							db.insertOrThrow(
								COMPLETIONS, null, completionValues(id, carriedDue, task.done)
							)
						}
						putNull(TASKS_DONE)
						putNull(TASKS_DONE_DUE)
					} else if (recurrence == Recurrence.NONE) {
						val due = task.dueOnOrBefore(localDate(now))
						val done = due?.let { takeCompletion(id, it) }
						if (done != null) {
							// Retain the occurrence and its anchor while the task is one-time.
							put(TASKS_DONE, done)
							put(TASKS_DONE_DUE, due)
							put(TASKS_START, task.startDate)
						}
					}
				}
			}
			val updated = db.update(
				TASKS,
				values,
				"$TASKS_ID = ?",
				arrayOf(id.toString())
			) > 0
			db.setTransactionSuccessful()
			return updated
		} finally {
			db.endTransaction()
		}
	}

	// Removes a completion and returns when it was done, so the done
	// time can move to the task without being listed twice.
	private fun takeCompletion(id: Long, dueDate: Long): Long? {
		val args = arrayOf(id.toString(), dueDate.toString())
		val done = db.rawQuery(
			"""SELECT $TASKS_DONE FROM $COMPLETIONS
				WHERE $COMPLETION_TASK = ? AND $COMPLETION_DUE = ?""",
			args
		).use { if (it.moveToFirst()) it.getLong(0) else null } ?: return null
		db.delete(
			COMPLETIONS,
			"$COMPLETION_TASK = ? AND $COMPLETION_DUE = ?",
			args
		)
		return done
	}

	fun removeTask(id: Long) {
		db.delete(TASKS, "$TASKS_ID = ?", arrayOf(id.toString()))
	}

	fun markDone(
		id: Long,
		dueDate: Long? = null,
		now: Long = System.currentTimeMillis()
	): Boolean {
		if (dueDate != null) {
			val task = getTask(id) ?: return false
			if (dueDate > localDate(now) || task.dueOnOrBefore(dueDate) != dueDate) {
				return false
			}
			return db.insertWithOnConflict(
				COMPLETIONS, null, completionValues(id, dueDate, now),
				SQLiteDatabase.CONFLICT_IGNORE
			) != -1L
		}
		return db.update(
			TASKS,
			ContentValues().apply { put(TASKS_DONE, now) },
			"$TASKS_ID = ? AND $TASKS_DONE IS NULL AND $TASKS_REPEAT = 'NONE'",
			arrayOf(id.toString())
		) > 0
	}

	fun reopen(id: Long, dueDate: Long?): Boolean {
		if (dueDate != null) {
			return db.delete(
				COMPLETIONS,
				"$COMPLETION_TASK = ? AND $COMPLETION_DUE = ?",
				arrayOf(id.toString(), dueDate.toString())
			) > 0
		}
		return db.update(
			TASKS,
			ContentValues().apply {
				putNull(TASKS_DONE)
				putNull(TASKS_DONE_DUE)
			},
			"$TASKS_ID = ?",
			arrayOf(id.toString())
		) > 0
	}

	fun getTask(id: Long): Task? = db.rawQuery(
		"SELECT * FROM $TASKS WHERE $TASKS_ID = ?",
		arrayOf(id.toString())
	).use {
		if (it.moveToFirst()) it.toTask() else null
	}

	fun getOpenTasks(now: Long = System.currentTimeMillis()): List<Task> {
		val today = localDate(now)
		return getOpenTasksForDate(today, today)
	}

	private fun getOpenTasksForDate(date: Long, today: Long): List<Task> =
		db.rawQuery(
			"""SELECT t.* FROM $TASKS t
			WHERE t.$TASKS_DONE IS NULL OR t.$TASKS_REPEAT != 'NONE'
			ORDER BY t.$TASKS_CREATED DESC, t.$TASKS_ID DESC""",
			null
		).use { cursor ->
			val tasks = ArrayList<Task>()
			while (cursor.moveToNext()) {
				val task = cursor.toTask()
				if (task.recurrence == Recurrence.NONE) {
					if (date == today || (date < today && localDate(task.created) == date)) {
						tasks.add(task)
					}
				} else {
					val due = task.dueOnOrBefore(date) ?: continue
					if ((date == today || due == date) && !hasCompletion(task.id, due)) {
						tasks.add(task.copy(done = null, dueDate = due, planned = date > today))
					}
				}
			}
			tasks
		}

	private fun hasCompletion(id: Long, dueDate: Long): Boolean = db.rawQuery(
		"""SELECT 1 FROM $COMPLETIONS
			WHERE $COMPLETION_TASK = ? AND $COMPLETION_DUE = ?""",
		arrayOf(id.toString(), dueDate.toString())
	).use { it.moveToFirst() }

	fun getTasksForDay(
		from: Long,
		to: Long,
		now: Long = System.currentTimeMillis()
	): List<Task> {
		val day = localDate(from)
		val today = localDate(now)
		val open = getOpenTasksForDate(day, today)
		val done = db.rawQuery(
			"""SELECT t.*, t.$TASKS_DONE AS completed_at, NULL AS occurrence
				FROM $TASKS t WHERE t.$TASKS_DONE >= ?1 AND t.$TASKS_DONE < ?2
				UNION ALL
				SELECT t.*, c.$TASKS_DONE, c.$COMPLETION_DUE
				FROM $COMPLETIONS c JOIN $TASKS t ON t.$TASKS_ID = c.$COMPLETION_TASK
				WHERE c.$TASKS_DONE >= ?1 AND c.$TASKS_DONE < ?2
				ORDER BY completed_at, $TASKS_CREATED DESC, $TASKS_ID DESC""",
			arrayOf(from.toString(), to.toString())
		).use { cursor ->
			val tasks = ArrayList<Task>()
			val completedAt = cursor.getColumnIndexOrThrow("completed_at")
			val occurrence = cursor.getColumnIndexOrThrow("occurrence")
			while (cursor.moveToNext()) {
				tasks.add(cursor.toTask().copy(
					done = cursor.getLong(completedAt),
					dueDate = cursor.longOrNull(occurrence)
				))
			}
			tasks
		}
		return open + done
	}

	fun getDoneTimestamps(from: Long, to: Long): List<Long> = db.rawQuery(
		"""SELECT $TASKS_DONE FROM $TASKS
			WHERE $TASKS_DONE >= ?1 AND $TASKS_DONE < ?2
			UNION ALL SELECT $TASKS_DONE FROM $COMPLETIONS
			WHERE $TASKS_DONE >= ?1 AND $TASKS_DONE < ?2""",
		arrayOf(from.toString(), to.toString())
	).use {
		val list = ArrayList<Long>()
		while (it.moveToNext()) list.add(it.getLong(0))
		list
	}

	private class OpenHelper(context: Context) :
		SQLiteOpenHelper(context, FILE_NAME, null, SCHEMA_VERSION) {
		override fun onConfigure(db: SQLiteDatabase) {
			db.setForeignKeyConstraintsEnabled(true)
		}

		override fun onCreate(db: SQLiteDatabase) {
			db.createTasks()
			db.createCompletions()
		}

		override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
			if (oldVersion < 2) {
				db.execSQL("ALTER TABLE $TASKS ADD COLUMN $TASKS_REPEAT TEXT NOT NULL DEFAULT 'NONE'")
				db.execSQL("ALTER TABLE $TASKS ADD COLUMN $TASKS_START INTEGER")
				db.createCompletions()
			}
			if (oldVersion < 3) {
				db.execSQL("ALTER TABLE $TASKS ADD COLUMN $TASKS_DONE_DUE INTEGER")
			}
		}
	}

	companion object {
		private const val SCHEMA_VERSION = 3
		const val FILE_NAME = "tasks.db"

		const val TASKS = "tasks"
		const val TASKS_ID = "_id"
		const val TASKS_TEXT = "text"
		const val TASKS_CREATED = "created"
		const val TASKS_DONE = "done"
		const val TASKS_DONE_DUE = "done_due_date"
		const val TASKS_REPEAT = "recurrence"
		const val TASKS_START = "start_date"
		const val COMPLETIONS = "completions"
		const val COMPLETION_TASK = "task_id"
		const val COMPLETION_DUE = "due_date"
	}
}

private fun SQLiteDatabase.createTasks() {
	execSQL(
		"""CREATE TABLE ${Database.TASKS} (
			${Database.TASKS_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
			${Database.TASKS_TEXT} TEXT NOT NULL,
			${Database.TASKS_CREATED} INTEGER NOT NULL,
			${Database.TASKS_DONE} INTEGER,
			${Database.TASKS_REPEAT} TEXT NOT NULL DEFAULT 'NONE',
			${Database.TASKS_START} INTEGER,
			${Database.TASKS_DONE_DUE} INTEGER)"""
	)
	execSQL(
		"""CREATE INDEX ${Database.TASKS}_${Database.TASKS_DONE}
			ON ${Database.TASKS} (${Database.TASKS_DONE})"""
	)
}

private fun SQLiteDatabase.createCompletions() {
	execSQL(
		"""CREATE TABLE ${Database.COMPLETIONS} (
			${Database.COMPLETION_TASK} INTEGER NOT NULL
				REFERENCES ${Database.TASKS}(${Database.TASKS_ID}) ON DELETE CASCADE,
			${Database.COMPLETION_DUE} INTEGER NOT NULL,
			${Database.TASKS_DONE} INTEGER NOT NULL,
			PRIMARY KEY (${Database.COMPLETION_TASK}, ${Database.COMPLETION_DUE}))"""
	)
	execSQL("CREATE INDEX completions_done ON ${Database.COMPLETIONS} (${Database.TASKS_DONE})")
}

private fun completionValues(id: Long, dueDate: Long, done: Long) = ContentValues().apply {
	put(Database.COMPLETION_TASK, id)
	put(Database.COMPLETION_DUE, dueDate)
	put(Database.TASKS_DONE, done)
}

private fun ContentValues.putRecurrence(recurrence: Recurrence, start: Long?) {
	put(Database.TASKS_REPEAT, recurrence.name)
	put(Database.TASKS_START, if (recurrence == Recurrence.NONE) null else requireNotNull(start))
}

private fun Cursor.longOrNull(index: Int): Long? =
	if (isNull(index)) null else getLong(index)

private fun Cursor.toTask(): Task = Task(
	getLong(getColumnIndexOrThrow(Database.TASKS_ID)),
	getString(getColumnIndexOrThrow(Database.TASKS_TEXT)),
	getLong(getColumnIndexOrThrow(Database.TASKS_CREATED)),
	longOrNull(getColumnIndexOrThrow(Database.TASKS_DONE)),
	Recurrence.valueOf(getString(getColumnIndexOrThrow(Database.TASKS_REPEAT))),
	longOrNull(getColumnIndexOrThrow(Database.TASKS_START)),
	carriedDueDate = longOrNull(getColumnIndexOrThrow(Database.TASKS_DONE_DUE))
)
