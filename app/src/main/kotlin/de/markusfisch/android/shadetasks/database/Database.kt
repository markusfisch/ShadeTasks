package de.markusfisch.android.shadetasks.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.provider.BaseColumns
import java.time.LocalDate

// A task is open from the day it's due until it's checked. When it's due
// follows from its rules. Only the rules and the completions are stored.
class Database(context: Context) {
	private val db: SQLiteDatabase = OpenHelper(context).writableDatabase

	// The task is due from the given date on.
	fun insertTask(
		text: String,
		start: LocalDate = LocalDate.now(),
		recurrence: Recurrence = Recurrence.NONE
	): Long = db.inTransaction {
		val id = insert(TASKS, null, ContentValues().apply {
			put(TASKS_TEXT, text)
		})
		if (id > 0L) insertRule(id, start, start, recurrence)
		id
	}

	fun updateTask(
		id: Long,
		text: String,
		recurrence: Recurrence?,
		now: Long = System.currentTimeMillis()
	): Boolean = db.inTransaction {
		getTask(id) ?: return@inTransaction false
		if (recurrence != null) changeRecurrence(id, recurrence, localDate(now))
		update(TASKS, ContentValues().apply {
			put(TASKS_TEXT, text)
		}, "$TASKS_ID = ?", arrayOf(id.toString())) > 0
	}

	// A new rule applies from tomorrow, so today and the past stay as they
	// are. Its intervals count from today. A task that hasn't started yet
	// keeps its start.
	private fun changeRecurrence(id: Long, recurrence: Recurrence, today: LocalDate) {
		val start = getStart(id)
		// A rule that doesn't apply yet can simply be replaced.
		db.delete(
			RULES, "$FK_TASK = ? AND $RULES_VALID_FROM > ?",
			arrayOf(id.toString(), today.toKey().toString())
		)
		if (start > today) {
			db.insertRule(id, start, start, recurrence)
		} else if (getTask(id)?.recurrence != recurrence) {
			db.insertRule(id, today.plusDays(1), today, recurrence)
		}
	}

	private fun getStart(taskId: Long): LocalDate = db.rawQuery(
		"SELECT MIN($RULES_VALID_FROM) FROM $RULES WHERE $FK_TASK = ?",
		arrayOf(taskId.toString())
	).use {
		it.moveToFirst()
		it.getDate(0)
	}

	// Stops a task from being due without touching its completions. An open
	// entry is closed today. If there's none, the task ends tomorrow, so an
	// entry that was checked today can still be reopened.
	// Returns false if the task is gone.
	fun endTask(
		id: Long,
		now: Long = System.currentTimeMillis()
	): Boolean = db.inTransaction {
		getTask(id) ?: return@inTransaction false
		val today = localDate(now)
		val isOpen = getOpenEntries(now).any { it.taskId == id }
		val end = if (isOpen) today else today.plusDays(1)
		delete(
			RULES, "$FK_TASK = ? AND $RULES_VALID_FROM >= ?",
			arrayOf(id.toString(), end.toKey().toString())
		)
		if (hasRule(id) || hasCompletion(id)) {
			insertRule(id, end, end, Recurrence.NONE, ends = true)
		} else {
			// Nothing is left that could ever be listed.
			removeTask(id)
		}
		true
	}

	private fun hasCompletion(taskId: Long): Boolean = db.rawQuery(
		"SELECT 1 FROM $COMPLETIONS WHERE $FK_TASK = ? LIMIT 1",
		arrayOf(taskId.toString())
	).use { it.moveToFirst() }

	private fun hasRule(taskId: Long): Boolean = db.rawQuery(
		"SELECT 1 FROM $RULES WHERE $FK_TASK = ? LIMIT 1",
		arrayOf(taskId.toString())
	).use { it.moveToFirst() }

	private fun SQLiteDatabase.insertRule(
		taskId: Long,
		validFrom: LocalDate,
		anchor: LocalDate,
		recurrence: Recurrence,
		ends: Boolean = false
	) {
		insertOrThrow(RULES, null, ContentValues().apply {
			put(FK_TASK, taskId)
			put(RULES_VALID_FROM, validFrom.toKey())
			put(RULES_ANCHOR, anchor.toKey())
			put(RULES_INTERVAL, recurrence.days)
			put(RULES_ENDS, ends)
		})
	}

	fun removeTask(id: Long) {
		db.delete(TASKS, "$TASKS_ID = ?", arrayOf(id.toString()))
	}

	// The recurrence is the one of the latest rule, even if it applies
	// from tomorrow only.
	fun getTask(id: Long): Task? = db.rawQuery(
		"""SELECT t.$TASKS_ID, t.$TASKS_TEXT,
				(SELECT r.$RULES_INTERVAL FROM $RULES r
					WHERE r.$FK_TASK = t.$TASKS_ID
					ORDER BY r.$RULES_VALID_FROM DESC LIMIT 1) AS $RULES_INTERVAL
			FROM $TASKS t WHERE t.$TASKS_ID = ?""",
		arrayOf(id.toString())
	).use { if (it.moveToFirst()) it.toTask() else null }

	// Returns false if the task is gone or the due date was already checked.
	fun check(
		taskId: Long,
		due: LocalDate,
		done: Long = System.currentTimeMillis()
	): Boolean = db.inTransaction {
		getTask(taskId) != null && insertWithOnConflict(
			COMPLETIONS, null, ContentValues().apply {
				put(FK_TASK, taskId)
				put(COMPLETIONS_DUE, due.toKey())
				put(COMPLETIONS_DONE, done)
			}, SQLiteDatabase.CONFLICT_IGNORE
		) > 0L
	}

	// Returns false if the due date wasn't checked.
	fun uncheck(taskId: Long, due: LocalDate): Boolean = db.delete(
		COMPLETIONS, "$FK_TASK = ? AND $COMPLETIONS_DUE = ?",
		arrayOf(taskId.toString(), due.toKey().toString())
	) > 0

	fun getOpenEntries(now: Long = System.currentTimeMillis()): List<Entry> =
		getEntries(localDate(now), now).filter { it.done == null }

	// Returns the tasks that are still open and were open on the given day
	// already, and those that were done on that day. An open task is listed
	// with its latest due date, so missed dates don't pile up. Future days
	// list the tasks that will be due.
	fun getEntries(
		day: LocalDate,
		now: Long = System.currentTimeMillis()
	): List<Entry> {
		val today = localDate(now)
		val checked = getCheckedDueDates()
		val open = getSchedules().mapNotNull { (id, text, schedule) ->
			val due = if (day <= today) {
				schedule.lastDue(day)
			} else {
				day.takeIf { schedule.isDue(it) }
			}
			due?.takeUnless { id to it in checked }?.let { Entry(id, text, it) }
		}
		return open + getDoneEntries(day)
	}

	// Ordered by task, newest first.
	private fun getSchedules(): List<Triple<Long, String, Schedule>> =
		db.rawQuery(
			"""SELECT t.$TASKS_ID, t.$TASKS_TEXT,
					r.$RULES_VALID_FROM, r.$RULES_ANCHOR, r.$RULES_INTERVAL,
					r.$RULES_ENDS
				FROM $TASKS t JOIN $RULES r ON r.$FK_TASK = t.$TASKS_ID
				ORDER BY t.$TASKS_ID DESC, r.$RULES_VALID_FROM""",
			null
		).use {
			buildList {
				while (it.moveToNext()) add(
					Triple(
						it.getLong(0),
						it.getString(1),
						Rule(
							it.getDate(2),
							it.getDate(3),
							Recurrence.of(it.getInt(4)),
							it.getInt(5) != 0
						)
					)
				)
			}
		}.groupBy { it.first }.map { (id, rows) ->
			Triple(id, rows.first().second, Schedule(rows.map { it.third }))
		}

	// Returns pairs of task ID and due date.
	private fun getCheckedDueDates(): Set<Pair<Long, LocalDate>> = db.rawQuery(
		"SELECT $FK_TASK, $COMPLETIONS_DUE FROM $COMPLETIONS",
		null
	).use {
		buildSet {
			while (it.moveToNext()) add(it.getLong(0) to it.getDate(1))
		}
	}

	private fun getDoneEntries(day: LocalDate): List<Entry> = db.rawQuery(
		"""SELECT t.$TASKS_ID, t.$TASKS_TEXT,
				c.$COMPLETIONS_DUE, c.$COMPLETIONS_DONE
			FROM $COMPLETIONS c JOIN $TASKS t ON t.$TASKS_ID = c.$FK_TASK
			WHERE c.$COMPLETIONS_DONE >= ? AND c.$COMPLETIONS_DONE < ?
			ORDER BY c.$COMPLETIONS_DONE, t.$TASKS_ID DESC""",
		arrayOf(dayStart(day).toString(), dayStart(day.plusDays(1)).toString())
	).use {
		buildList {
			while (it.moveToNext()) add(
				Entry(it.getLong(0), it.getString(1), it.getDate(2), it.getLong(3))
			)
		}
	}

	// Returns the dates on which tasks were done from the first date up to,
	// but not including, the second.
	fun getDoneDates(from: LocalDate, to: LocalDate): Set<LocalDate> = db.rawQuery(
		"""SELECT $COMPLETIONS_DONE FROM $COMPLETIONS
			WHERE $COMPLETIONS_DONE >= ? AND $COMPLETIONS_DONE < ?""",
		arrayOf(dayStart(from).toString(), dayStart(to).toString())
	).use {
		buildSet {
			while (it.moveToNext()) add(localDate(it.getLong(0)))
		}
	}

	private class OpenHelper(context: Context) :
		SQLiteOpenHelper(context, FILE_NAME, null, SCHEMA_VERSION) {
		override fun onConfigure(db: SQLiteDatabase) {
			db.setForeignKeyConstraintsEnabled(true)
		}

		override fun onCreate(db: SQLiteDatabase) {
			// SQLite has no date types. A DATE column holds midnight UTC
			// of the date, a TIMESTAMP column a point in time. Both are in
			// milliseconds since the epoch.
			db.execSQL(
				"""CREATE TABLE $TASKS (
					$TASKS_ID INTEGER PRIMARY KEY AUTOINCREMENT,
					$TASKS_TEXT TEXT NOT NULL)"""
			)
			db.execSQL(
				"""CREATE TABLE $RULES (
					$FK_TASK INTEGER NOT NULL REFERENCES $TASKS($TASKS_ID) ON DELETE CASCADE,
					$RULES_VALID_FROM DATE NOT NULL,
					$RULES_ANCHOR DATE NOT NULL,
					$RULES_INTERVAL INTEGER NOT NULL
						CHECK ($RULES_INTERVAL >= 0),
					$RULES_ENDS INTEGER NOT NULL DEFAULT 0,
					PRIMARY KEY ($FK_TASK, $RULES_VALID_FROM))"""
			)
			db.execSQL(
				"""CREATE TABLE $COMPLETIONS (
					$FK_TASK INTEGER NOT NULL REFERENCES $TASKS($TASKS_ID) ON DELETE CASCADE,
					$COMPLETIONS_DUE DATE NOT NULL,
					$COMPLETIONS_DONE TIMESTAMP NOT NULL,
					PRIMARY KEY ($FK_TASK, $COMPLETIONS_DUE))"""
			)
		}

		override fun onUpgrade(
			db: SQLiteDatabase,
			oldVersion: Int,
			newVersion: Int
		) = Unit

		override fun onDowngrade(
			db: SQLiteDatabase,
			oldVersion: Int,
			newVersion: Int
		) = Unit
	}

	companion object {
		private const val SCHEMA_VERSION = 1

		const val FILE_NAME = "tasks.db"
		const val TASKS = "tasks"
		private const val TASKS_ID = BaseColumns._ID
		private const val TASKS_TEXT = "text"
		private const val FK_TASK = "fk_task"

		// A rule applies from its date until the next rule of its task.
		private const val RULES = "rules"
		private const val RULES_VALID_FROM = "valid_from"

		// The date the intervals count from.
		private const val RULES_ANCHOR = "anchor"
		private const val RULES_INTERVAL = "interval_days"

		// Not 0 if the task ends with this rule.
		private const val RULES_ENDS = "ends"

		// The due dates that were checked, and when the task was done.
		const val COMPLETIONS = "completions"
		private const val COMPLETIONS_DUE = "due"
		private const val COMPLETIONS_DONE = "done"

		private const val DAY_IN_MS = 24 * 60 * 60 * 1000L

		private fun LocalDate.toKey(): Long = toEpochDay() * DAY_IN_MS

		private fun Cursor.getDate(column: Int): LocalDate =
			LocalDate.ofEpochDay(getLong(column) / DAY_IN_MS)

		private fun Cursor.toTask(): Task = Task(
			getLong(getColumnIndexOrThrow(TASKS_ID)),
			getString(getColumnIndexOrThrow(TASKS_TEXT)),
			Recurrence.of(getInt(getColumnIndexOrThrow(RULES_INTERVAL)))
		)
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
