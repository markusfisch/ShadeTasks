package de.markusfisch.android.today.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.InputStream
import java.io.OutputStream

class Database(context: Context) {
	private val db: SQLiteDatabase = OpenHelper(context).writableDatabase
	private val cacheDir: File = context.cacheDir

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
		val task = getTask(id) ?: return false
		return db.update(
			TASKS,
			ContentValues().apply {
				put(TASKS_TEXT, text)
				if (task.recurrence != recurrence) {
					// Keep the original anchor date so switching between
					// recurrences doesn't move the task to another day.
					putRecurrence(recurrence, task.startDate ?: localDate(now))
					// Recurring tasks track completions per occurrence.
					// A stale done time would list them as done, too.
					if (task.recurrence == Recurrence.NONE) {
						putNull(TASKS_DONE)
					}
				}
			},
			"$TASKS_ID = ?",
			arrayOf(id.toString())
		) > 0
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
				COMPLETIONS, null, ContentValues().apply {
					put(COMPLETION_TASK, id)
					put(COMPLETION_DUE, dueDate)
					put(TASKS_DONE, now)
				}, SQLiteDatabase.CONFLICT_IGNORE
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
			ContentValues().apply { putNull(TASKS_DONE) },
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
			"""SELECT t.*, (
				SELECT MAX(c.$COMPLETION_DUE) FROM $COMPLETIONS c
				WHERE c.$COMPLETION_TASK = t.$TASKS_ID
					AND c.$COMPLETION_DUE <= ?
			) AS completed_due
			FROM $TASKS t
			WHERE t.$TASKS_DONE IS NULL OR t.$TASKS_REPEAT != 'NONE'
			ORDER BY t.$TASKS_CREATED DESC, t.$TASKS_ID DESC""",
			arrayOf(date.toString())
		).use { cursor ->
			val tasks = ArrayList<Task>()
			val completed = cursor.getColumnIndexOrThrow("completed_due")
			while (cursor.moveToNext()) {
				val task = cursor.toTask()
				if (task.recurrence == Recurrence.NONE) {
					if (date == today || (date < today && localDate(task.created) == date)) {
						tasks.add(task)
					}
				} else {
					val due = task.dueOnOrBefore(date) ?: continue
					if ((date == today || due == date) &&
						(cursor.isNull(completed) || cursor.getLong(completed) < due)
					) {
						tasks.add(task.copy(done = null, dueDate = due, planned = date > today))
					}
				}
			}
			tasks
		}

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

	// Writes a standalone copy of all tasks. Copying the database file
	// directly isn't safe because of write-ahead logging.
	fun exportTo(out: OutputStream) {
		val file = File.createTempFile("export", ".db", cacheDir)
		try {
			file.delete()
			SQLiteDatabase.openOrCreateDatabase(file, null).use { dst ->
				dst.setForeignKeyConstraintsEnabled(true)
				dst.createTasks()
				dst.createCompletions()
				dst.version = SCHEMA_VERSION
				dst.replaceTasksFrom(db)
			}
			file.inputStream().use { it.copyTo(out) }
		} finally {
			// Also removes -journal, -wal and -shm files.
			SQLiteDatabase.deleteDatabase(file)
		}
	}

	// Replaces all tasks with the tasks from the given database.
	// Returns false if the input isn't a valid export.
	fun importFrom(input: InputStream): Boolean {
		val file = File.createTempFile("import", ".db", cacheDir)
		try {
			file.outputStream().use { input.copyTo(it) }
			val src = try {
				SQLiteDatabase.openDatabase(
					file.path,
					null,
					SQLiteDatabase.OPEN_READONLY
				)
			} catch (_: Exception) {
				return false
			}
			try {
				src.use { db.replaceTasksFrom(it) }
			} catch (_: Exception) {
				return false
			}
			return true
		} finally {
			SQLiteDatabase.deleteDatabase(file)
		}
	}

	private fun SQLiteDatabase.replaceTasksFrom(source: SQLiteDatabase) {
		require(source.version in 0..SCHEMA_VERSION)
		val hasRecurrence = source.version >= SCHEMA_VERSION
		beginTransaction()
		try {
			delete(TASKS, null, null)
			val imported = HashSet<Long>()
			source.rawQuery("SELECT * FROM $TASKS", null).use { cursor ->
				while (cursor.moveToNext()) {
					val task = cursor.toTask(hasRecurrence)
					val text = normalizeTaskText(task.text) ?: continue
					imported.add(task.id)
					insertOrThrow(TASKS, null, ContentValues().apply {
						put(TASKS_ID, task.id)
						put(TASKS_TEXT, text)
						put(TASKS_CREATED, task.created)
						put(TASKS_DONE, task.done)
						putRecurrence(task.recurrence, task.startDate)
					})
				}
			}
			if (hasRecurrence) {
				source.rawQuery(
					"SELECT $COMPLETION_TASK, $COMPLETION_DUE, $TASKS_DONE FROM $COMPLETIONS",
					null
				).use { cursor ->
					while (cursor.moveToNext()) {
						// Skip completions of tasks that weren't imported
						// because they would violate the foreign key.
						val taskId = cursor.getLong(0)
						if (taskId !in imported) continue
						insertOrThrow(COMPLETIONS, null, ContentValues().apply {
							put(COMPLETION_TASK, taskId)
							put(COMPLETION_DUE, cursor.getLong(1))
							put(TASKS_DONE, cursor.getLong(2))
						})
					}
				}
			}
			setTransactionSuccessful()
		} finally {
			endTransaction()
		}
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
		}
	}

	companion object {
		private const val SCHEMA_VERSION = 2
		const val FILE_NAME = "tasks.db"

		const val TASKS = "tasks"
		const val TASKS_ID = "_id"
		const val TASKS_TEXT = "text"
		const val TASKS_CREATED = "created"
		const val TASKS_DONE = "done"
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
			${Database.TASKS_START} INTEGER)"""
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

private fun Task.dueOnOrBefore(day: Long): Long? =
	startDate?.let { recurrence.latestDue(it, day) }

private fun ContentValues.putRecurrence(recurrence: Recurrence, start: Long?) {
	put(Database.TASKS_REPEAT, recurrence.name)
	put(Database.TASKS_START, if (recurrence == Recurrence.NONE) null else requireNotNull(start))
}

private fun Cursor.longOrNull(index: Int): Long? =
	if (isNull(index)) null else getLong(index)

private fun Cursor.toTask(hasRecurrence: Boolean = true): Task = Task(
	getLong(getColumnIndexOrThrow(Database.TASKS_ID)),
	getString(getColumnIndexOrThrow(Database.TASKS_TEXT)),
	getLong(getColumnIndexOrThrow(Database.TASKS_CREATED)),
	longOrNull(getColumnIndexOrThrow(Database.TASKS_DONE)),
	if (hasRecurrence) Recurrence.valueOf(getString(getColumnIndexOrThrow(Database.TASKS_REPEAT)))
	else Recurrence.NONE,
	if (hasRecurrence) longOrNull(getColumnIndexOrThrow(Database.TASKS_START)) else null
)
