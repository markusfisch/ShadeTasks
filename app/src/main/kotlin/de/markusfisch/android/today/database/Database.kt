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
		put(TASKS_INTERVAL, recurrence.days)
	})

	fun updateTask(
		id: Long,
		text: String,
		recurrence: Recurrence?
	): Boolean = db.inTransaction {
		val task = getTask(id) ?: return@inTransaction false
		// A one-time completion becomes history when the task starts
		// repeating.
		val done = task.done
		val startsRepeating = recurrence != null &&
			recurrence != Recurrence.NONE &&
			task.recurrence == Recurrence.NONE
		if (startsRepeating && done != null) {
			insertCompletion(id, done)
		}
		update(TASKS, ContentValues().apply {
			put(TASKS_TEXT, text)
			recurrence?.let { put(TASKS_INTERVAL, it.days) }
			if (startsRepeating) putNull(TASKS_DONE)
		}, "$TASKS_ID = ?", arrayOf(id.toString())) > 0
	}

	fun removeTask(id: Long) {
		db.delete(TASKS, "$TASKS_ID = ?", arrayOf(id.toString()))
	}

	fun markDone(
		id: Long,
		recurrence: Recurrence,
		intervalStart: Long?,
		now: Long = System.currentTimeMillis()
	): Boolean = db.inTransaction {
		val task = getTask(id) ?: return@inTransaction false
		if (task.done != null ||
			task.recurrence != recurrence ||
			now < task.created ||
			task.intervalStart(localDate(now)) != intervalStart
		) {
			return@inTransaction false
		}
		if (intervalStart == null) {
			update(TASKS, ContentValues().apply { put(TASKS_DONE, now) },
				"$TASKS_ID = ?", arrayOf(id.toString())) > 0
		} else if (hasCompletion(task, intervalStart)) {
			false
		} else {
			insertCompletion(id, now)
			true
		}
	}

	fun reopen(task: Task): Boolean {
		val done = task.done ?: return false
		val completion = task.completionId
		return if (completion != null) {
			db.delete(
				COMPLETIONS,
				"$COMPLETION_ID = ?",
				arrayOf(completion.toString())
			) > 0
		} else {
			db.update(
				TASKS,
				ContentValues().apply { putNull(TASKS_DONE) },
				"$TASKS_ID = ? AND $TASKS_DONE = ?",
				arrayOf(task.id.toString(), done.toString())
			) > 0
		}
	}

	fun getTask(id: Long): Task? = db.rawQuery(
		"SELECT * FROM $TASKS WHERE $TASKS_ID = ?", arrayOf(id.toString())
	).use { if (it.moveToFirst()) it.toTask() else null }

	fun getOpenTasks(now: Long = System.currentTimeMillis()): List<Task> =
		getOpenTasksForDate(localDate(now), localDate(now))

	private fun getOpenTasksForDate(
		day: Long,
		today: Long
	): List<Task> = db.rawQuery(
		"""SELECT * FROM $TASKS WHERE $TASKS_DONE IS NULL AND $TASKS_CREATED < ?
			ORDER BY $TASKS_CREATED DESC, $TASKS_ID DESC""",
		arrayOf(localDayStart(day + DAY).toString())
	).use { cursor ->
		buildList {
			while (cursor.moveToNext()) {
				val task = cursor.toTask()
				val start = task.intervalStart(day)
				if (start == null) {
					if (day <= today) add(task)
				} else if (!hasCompletion(task, start)) {
					add(
						task.copy(
							intervalStart = start,
							planned = day > today
						)
					)
				}
			}
		}
	}

	private fun hasCompletion(
		task: Task,
		start: Long
	): Boolean = db.rawQuery(
		"""SELECT 1 FROM $COMPLETIONS WHERE $COMPLETION_TASK = ?
			AND $COMPLETION_DONE >= ? AND $COMPLETION_DONE < ? LIMIT 1""",
		arrayOf(
			task.id.toString(),
			localDayStart(start).toString(),
			localDayStart(start + task.recurrence.days * DAY).toString()
		)
	).use { it.moveToFirst() }

	private fun insertCompletion(taskId: Long, done: Long) {
		db.insertOrThrow(COMPLETIONS, null, ContentValues().apply {
			put(COMPLETION_TASK, taskId)
			put(COMPLETION_DONE, done)
		})
	}

	fun getTasksForDay(
		from: Long,
		to: Long,
		now: Long = System.currentTimeMillis()
	): List<Task> {
		val open = getOpenTasksForDate(localDate(from), localDate(now))
		val done = db.rawQuery(
			"""SELECT t.*, t.$TASKS_DONE AS $COMPLETED_AT, NULL AS $COMPLETED_ID
				FROM $TASKS t WHERE t.$TASKS_DONE >= ?1 AND t.$TASKS_DONE < ?2
				UNION ALL
				SELECT t.*, c.$COMPLETION_DONE, c.$COMPLETION_ID
				FROM $COMPLETIONS c JOIN $TASKS t ON t.$TASKS_ID = c.$COMPLETION_TASK
				WHERE c.$COMPLETION_DONE >= ?1 AND c.$COMPLETION_DONE < ?2
				ORDER BY $COMPLETED_AT, $TASKS_CREATED DESC, $TASKS_ID DESC, $COMPLETED_ID""",
			arrayOf(from.toString(), to.toString())
		).use { cursor ->
			buildList {
				val time = cursor.getColumnIndexOrThrow(COMPLETED_AT)
				val id = cursor.getColumnIndexOrThrow(COMPLETED_ID)
				while (cursor.moveToNext()) {
					add(
						cursor.toTask().copy(
							done = cursor.getLong(time),
							completionId = cursor.longOrNull(id)
						)
					)
				}
			}
		}
		return open + done
	}

	fun getDoneTimestamps(from: Long, to: Long): List<Long> = db.rawQuery(
		"""SELECT $TASKS_DONE FROM $TASKS WHERE $TASKS_DONE >= ?1 AND $TASKS_DONE < ?2
			UNION ALL SELECT $COMPLETION_DONE FROM $COMPLETIONS
			WHERE $COMPLETION_DONE >= ?1 AND $COMPLETION_DONE < ?2""",
		arrayOf(from.toString(), to.toString())
	).use { cursor ->
		buildList {
			while (cursor.moveToNext()) add(cursor.getLong(0))
		}
	}

	private class OpenHelper(context: Context) :
		SQLiteOpenHelper(context, FILE_NAME, null, SCHEMA_VERSION) {
		override fun onConfigure(db: SQLiteDatabase) {
			db.setForeignKeyConstraintsEnabled(true)
		}

		override fun onCreate(db: SQLiteDatabase) {
			db.execSQL(
				"""CREATE TABLE $TASKS (
					$TASKS_ID INTEGER PRIMARY KEY AUTOINCREMENT,
					$TASKS_TEXT TEXT NOT NULL,
					$TASKS_CREATED TIMESTAMP NOT NULL,
					$TASKS_DONE TIMESTAMP,
					$TASKS_INTERVAL INTEGER NOT NULL DEFAULT 0
						CHECK ($TASKS_INTERVAL IN (0, 1, 7, 30)))"""
			)
			db.execSQL(
				"""CREATE TABLE $COMPLETIONS (
					$COMPLETION_ID INTEGER PRIMARY KEY AUTOINCREMENT,
					$COMPLETION_TASK INTEGER NOT NULL REFERENCES $TASKS($TASKS_ID) ON DELETE CASCADE,
					$COMPLETION_DONE TIMESTAMP NOT NULL)"""
			)
			db.createIndexes()
		}

		override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
			db.execSQL("ALTER TABLE $TASKS RENAME TO $OLD_TASKS")
			if (oldVersion >= 2) {
				db.execSQL("ALTER TABLE $COMPLETIONS RENAME TO $OLD_COMPLETIONS")
			}
			onCreate(db)

			val interval = if (oldVersion == 1) "0" else """
				CASE $OLD_TASKS_REPEAT WHEN 'DAILY' THEN 1 WHEN 'WEEKLY' THEN 7
					WHEN 'MONTHLY' THEN 30 ELSE 0 END
			"""
			db.execSQL(
				"""INSERT INTO $TASKS ($TASKS_ID, $TASKS_TEXT, $TASKS_CREATED, $TASKS_DONE, $TASKS_INTERVAL)
					SELECT $TASKS_ID, $TASKS_TEXT, $TASKS_CREATED, $TASKS_DONE, $interval FROM $OLD_TASKS"""
			)
			// Keep deleted IDs reserved for notification intents issued before the upgrade.
			db.execSQL(
				"""INSERT INTO sqlite_sequence (name, seq)
					SELECT '$TASKS', seq FROM sqlite_sequence WHERE name = '$OLD_TASKS'
					AND NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name = '$TASKS')"""
			)
			db.execSQL(
				"""UPDATE sqlite_sequence SET seq = MAX(seq, COALESCE(
					(SELECT seq FROM sqlite_sequence WHERE name = '$OLD_TASKS'), 0))
					WHERE name = '$TASKS'"""
			)
			if (oldVersion >= 2) {
				db.execSQL(
					"""INSERT INTO $COMPLETIONS ($COMPLETION_TASK, $COMPLETION_DONE)
						SELECT $OLD_COMPLETION_TASK, $OLD_COMPLETION_DONE FROM $OLD_COMPLETIONS"""
				)
				db.execSQL("DROP TABLE $OLD_COMPLETIONS")
			}
			db.execSQL("DROP TABLE $OLD_TASKS")
		}

		private fun SQLiteDatabase.createIndexes() {
			execSQL("CREATE INDEX tasks_by_done ON $TASKS ($TASKS_DONE)")
			execSQL("CREATE INDEX completions_by_task_and_done ON $COMPLETIONS ($COMPLETION_TASK, $COMPLETION_DONE)")
			execSQL("CREATE INDEX completions_by_done ON $COMPLETIONS ($COMPLETION_DONE)")
		}
	}

	companion object {
		private const val SCHEMA_VERSION = 4
		const val FILE_NAME = "tasks.db"
		const val TASKS = "tasks"
		const val TASKS_ID = "_id"
		const val TASKS_TEXT = "text"
		const val TASKS_CREATED = "created"
		const val TASKS_DONE = "done"
		const val TASKS_INTERVAL = "interval_days"

		private const val COMPLETIONS = "completions"
		private const val COMPLETION_ID = "_id"
		private const val COMPLETION_TASK = "fk_task"
		private const val COMPLETION_DONE = "done"
		private const val COMPLETED_AT = "completed_at"
		private const val COMPLETED_ID = "completion_id"

		private const val OLD_TASKS = "old_tasks"
		private const val OLD_COMPLETIONS = "old_completions"
		private const val OLD_TASKS_REPEAT = "recurrence"
		private const val OLD_COMPLETION_TASK = "task_id"
		private const val OLD_COMPLETION_DONE = "done"
	}
}

private inline fun <T> SQLiteDatabase.inTransaction(action: SQLiteDatabase.() -> T): T {
	beginTransaction()
	try {
		val result = action()
		setTransactionSuccessful()
		return result
	} finally {
		endTransaction()
	}
}

private fun Cursor.longOrNull(index: Int): Long? =
	if (isNull(index)) null else getLong(index)

private fun Cursor.toTask(): Task = Task(
	getLong(getColumnIndexOrThrow(Database.TASKS_ID)),
	getString(getColumnIndexOrThrow(Database.TASKS_TEXT)),
	getLong(getColumnIndexOrThrow(Database.TASKS_CREATED)),
	longOrNull(getColumnIndexOrThrow(Database.TASKS_DONE)),
	Recurrence.entries.first { it.days == getInt(getColumnIndexOrThrow(Database.TASKS_INTERVAL)) }
)
