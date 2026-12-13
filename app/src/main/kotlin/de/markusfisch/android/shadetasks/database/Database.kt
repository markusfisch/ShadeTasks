package de.markusfisch.android.shadetasks.database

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
		put(TASKS_START_DATE, localDate(now))
		put(TASKS_INTERVAL, recurrence.days)
	})

	fun updateTask(
		id: Long,
		text: String,
		recurrence: Recurrence?,
		now: Long = System.currentTimeMillis()
	): Boolean = db.inTransaction {
		val task = getTask(id) ?: return@inTransaction false
		val values = ContentValues().apply { put(TASKS_TEXT, text) }
		if (recurrence != null && recurrence != task.recurrence) {
			changeRecurrence(task, recurrence, localDate(now), values)
		}
		update(TASKS, values, "$TASKS_ID = ?", arrayOf(id.toString())) > 0
	}

	// Changing the recurrence must never change whether the task is open
	// today. So move the completion to where the new recurrence expects it
	// and let the intervals start on a date that preserves today's state.
	private fun changeRecurrence(
		task: Task,
		recurrence: Recurrence,
		today: Long,
		values: ContentValues
	) {
		val interval = task.intervalStart(today)
		val completion = when {
			task.recurrence == Recurrence.NONE -> null
			interval != null -> latestCompletion(task, intervalSpan(task, interval))
			// The last change postponed the start because the task was done.
			else -> latestCompletion(task)
		}
		val done = task.done ?: completion?.done

		// Completions before the current interval no longer count.
		var start = interval ?: done?.let { localDate(it) } ?: today
		if (recurrence != Recurrence.NONE && done != null) {
			val current = recurrence.intervalStart(start, today)
			if (current != null && localDate(done) < current) {
				// The completion is too old for the new recurrence. Start
				// with the next interval so the task stays done today.
				start = current + recurrence.days * DAY
			}
		}

		values.put(TASKS_INTERVAL, recurrence.days)
		values.put(TASKS_START_DATE, start)
		if (recurrence == Recurrence.NONE) {
			completion?.let {
				deleteCompletion(it.id)
				values.put(TASKS_DONE, it.done)
			}
		} else if (task.done != null) {
			insertCompletion(task.id, task.done)
			values.putNull(TASKS_DONE)
		}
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
			localDate(now) < task.startDate ||
			task.intervalStart(localDate(now)) != intervalStart
		) {
			return@inTransaction false
		}
		if (intervalStart == null) {
			update(
				TASKS, ContentValues().apply { put(TASKS_DONE, now) },
				"$TASKS_ID = ?", arrayOf(id.toString())
			) > 0
		} else if (latestCompletion(task, intervalSpan(task, intervalStart)) != null) {
			false
		} else {
			insertCompletion(id, now)
			true
		}
	}

	fun reopen(
		task: Task,
		now: Long = System.currentTimeMillis()
	): Boolean = db.inTransaction {
		val done = task.done ?: return@inTransaction false
		val completion = task.completionId
		if (completion != null) {
			reopenCompletion(task.id, completion, localDate(now))
		} else {
			update(
				TASKS,
				ContentValues().apply { putNull(TASKS_DONE) },
				"$TASKS_ID = ? AND $TASKS_DONE = ?",
				arrayOf(task.id.toString(), done.toString())
			) > 0
		}
	}

	private fun reopenCompletion(
		taskId: Long,
		completionId: Long,
		today: Long
	): Boolean {
		val task = getTask(taskId) ?: return false
		// If the start was postponed because of this completion (see
		// changeRecurrence()), the task is due again without it.
		if (task.startDate > today &&
			latestCompletion(task)?.id == completionId
		) {
			db.update(
				TASKS,
				ContentValues().apply { put(TASKS_START_DATE, today) },
				"$TASKS_ID = ?",
				arrayOf(taskId.toString())
			)
		}
		return deleteCompletion(completionId)
	}

	fun getTask(id: Long): Task? = db.rawQuery(
		"SELECT * FROM $TASKS WHERE $TASKS_ID = ?", arrayOf(id.toString())
	).use { if (it.moveToFirst()) it.toTask() else null }

	fun getOpenTasks(now: Long = System.currentTimeMillis()): List<Task> =
		getOpenTasksForDate(localDate(now), localDate(now))

	private fun getOpenTasksForDate(
		day: Long,
		today: Long
	): List<Task> {
		val candidates = db.rawQuery(
			"""SELECT * FROM $TASKS WHERE $TASKS_DONE IS NULL AND $TASKS_START_DATE <= ?
				ORDER BY $TASKS_ID DESC""",
			arrayOf(day.toString())
		).use { cursor ->
			buildList {
				while (cursor.moveToNext()) {
					val task = cursor.toTask()
					add(task to task.intervalStart(day))
				}
			}
		}
		val completed = getTasksCompletedIn(
			candidates.mapNotNull { (task, start) ->
				start?.let { task to it }
			}
		)
		return candidates.mapNotNull { (task, start) ->
			when {
				start == null -> task.takeIf { day <= today }
				task.id in completed -> null
				else -> task.copy(intervalStart = start, planned = day > today)
			}
		}
	}

	// Returns the ids of the tasks that have a completion in the interval
	// paired with them, using one query for all of them.
	private fun getTasksCompletedIn(
		intervals: List<Pair<Task, Long>>
	): Set<Long> {
		if (intervals.isEmpty()) return emptySet()
		val spans = intervals.associate { (task, start) ->
			task.id to intervalSpan(task, start)
		}
		val from = spans.values.minOf { it.from }
		val to = spans.values.maxOf { it.to }
		return db.rawQuery(
			"""SELECT $COMPLETION_TASK, $COMPLETION_DONE FROM $COMPLETIONS
				WHERE $COMPLETION_DONE >= ? AND $COMPLETION_DONE < ?""",
			arrayOf(from.toString(), to.toString())
		).use { cursor ->
			buildSet {
				while (cursor.moveToNext()) {
					val id = cursor.getLong(0)
					val span = spans[id] ?: continue
					val done = cursor.getLong(1)
					if (done >= span.from && done < span.to) add(id)
				}
			}
		}
	}

	private fun latestCompletion(
		task: Task,
		span: TimeSpan = TimeSpan(Long.MIN_VALUE, Long.MAX_VALUE)
	): Completion? = db.rawQuery(
		"""SELECT $COMPLETION_ID, $COMPLETION_DONE FROM $COMPLETIONS
			WHERE $COMPLETION_TASK = ?
			AND $COMPLETION_DONE >= ? AND $COMPLETION_DONE < ?
			ORDER BY $COMPLETION_DONE DESC LIMIT 1""",
		arrayOf(
			task.id.toString(),
			span.from.toString(),
			span.to.toString()
		)
	).use {
		if (it.moveToFirst()) Completion(it.getLong(0), it.getLong(1)) else null
	}

	// Match completion timestamps against the interval in the current time
	// zone, just like the calendar history. After a time zone change, a
	// completion near midnight can move to a neighboring interval. We accept
	// that edge case to avoid storing a separate interval key.
	private fun intervalSpan(task: Task, start: Long) = TimeSpan(
		localDayStart(start),
		localDayStart(start + task.recurrence.days * DAY)
	)

	// A span of time from "from" (inclusive) to "to" (exclusive).
	private class TimeSpan(val from: Long, val to: Long)

	private class Completion(val id: Long, val done: Long)

	private fun deleteCompletion(id: Long): Boolean = db.delete(
		COMPLETIONS, "$COMPLETION_ID = ?", arrayOf(id.toString())
	) > 0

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
				ORDER BY $COMPLETED_AT, $TASKS_ID DESC, $COMPLETED_ID""",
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
			// SQLite has no date types. A DATE column holds a date key in
			// milliseconds (see localDate()), a TIMESTAMP column a point in
			// time in milliseconds since the epoch.
			db.execSQL(
				"""CREATE TABLE $TASKS (
					$TASKS_ID INTEGER PRIMARY KEY AUTOINCREMENT,
					$TASKS_TEXT TEXT NOT NULL,
					$TASKS_START_DATE DATE NOT NULL,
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
			db.execSQL("CREATE INDEX tasks_by_done ON $TASKS ($TASKS_DONE)")
			db.execSQL(
				"""CREATE INDEX completions_by_task_and_done
					ON $COMPLETIONS ($COMPLETION_TASK, $COMPLETION_DONE)"""
			)
			db.execSQL("CREATE INDEX completions_by_done ON $COMPLETIONS ($COMPLETION_DONE)")
		}

		override fun onUpgrade(
			db: SQLiteDatabase,
			oldVersion: Int,
			newVersion: Int
		) {
			throw IllegalStateException(
				"No migration from schema version $oldVersion to $newVersion"
			)
		}
	}

	companion object {
		private const val SCHEMA_VERSION = 1

		const val FILE_NAME = "tasks.db"
		const val TASKS = "tasks"
		const val TASKS_ID = "_id"
		const val TASKS_TEXT = "text"
		// Named after its initial value. Renaming it would need a migration.
		const val TASKS_START_DATE = "created_date"
		const val TASKS_DONE = "done"
		const val TASKS_INTERVAL = "interval_days"

		private const val COMPLETIONS = "completions"
		private const val COMPLETION_ID = "_id"
		private const val COMPLETION_TASK = "fk_task"
		private const val COMPLETION_DONE = "done"
		private const val COMPLETED_AT = "completed_at"
		private const val COMPLETED_ID = "completion_id"
	}
}

private inline fun <T> SQLiteDatabase.inTransaction(
	action: SQLiteDatabase.() -> T
): T {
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
	getLong(getColumnIndexOrThrow(Database.TASKS_START_DATE)),
	longOrNull(getColumnIndexOrThrow(Database.TASKS_DONE)),
	Recurrence.entries.first {
		it.days == getInt(getColumnIndexOrThrow(Database.TASKS_INTERVAL))
	}
)
