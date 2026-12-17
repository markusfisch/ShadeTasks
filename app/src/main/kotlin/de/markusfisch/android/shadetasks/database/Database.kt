package de.markusfisch.android.shadetasks.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.provider.BaseColumns

class Database(context: Context) {
	private val db: SQLiteDatabase = OpenHelper(context).writableDatabase

	fun insertTask(
		text: String,
		now: Long = System.currentTimeMillis(),
		recurrence: Recurrence = Recurrence.NONE
	): Long = db.inTransaction {
		val today = localDate(now)
		val id = insert(TASKS, null, ContentValues().apply {
			put(TASKS_TEXT, text)
			put(TASKS_INTERVAL, recurrence.days)
			put(TASKS_NEXT, recurrence.next(today, today))
		})
		if (id > 0L) insertEntry(id, today)
		id
	}

	// Changing the recurrence only changes when the task is due next, which
	// is tomorrow at the earliest. It never touches the entries.
	fun updateTask(
		id: Long,
		text: String,
		recurrence: Recurrence?,
		now: Long = System.currentTimeMillis()
	): Boolean = db.inTransaction {
		val today = localDate(now)
		addDueEntries(today)
		val task = getTask(id) ?: return@inTransaction false
		update(TASKS, ContentValues().apply {
			put(TASKS_TEXT, text)
			if (recurrence != null && recurrence != task.recurrence) {
				put(TASKS_INTERVAL, recurrence.days)
				put(TASKS_NEXT, recurrence.next(lastDue(id, today) ?: today, today))
			}
		}, WHERE_TASK, arrayOf(id.toString())) > 0
	}

	fun removeTask(id: Long) {
		db.delete(TASKS, WHERE_TASK, arrayOf(id.toString()))
	}

	fun getTask(id: Long): Task? = db.rawQuery(
		"SELECT * FROM $TASKS WHERE $TASKS_ID = ?", arrayOf(id.toString())
	).use { if (it.moveToFirst()) it.toTask() else null }

	// Returns false if the entry is gone or was already checked.
	fun check(entryId: Long, now: Long = System.currentTimeMillis()): Boolean =
		db.update(
			ENTRIES, ContentValues().apply { put(ENTRIES_DONE, now) },
			"$ENTRIES_ID = ? AND $ENTRIES_DONE IS NULL",
			arrayOf(entryId.toString())
		) > 0

	// Returns false if the entry is gone or was already unchecked.
	fun uncheck(entryId: Long): Boolean = db.update(
		ENTRIES, ContentValues().apply { putNull(ENTRIES_DONE) },
		"$ENTRIES_ID = ? AND $ENTRIES_DONE IS NOT NULL",
		arrayOf(entryId.toString())
	) > 0

	fun getOpenEntries(now: Long = System.currentTimeMillis()): List<Entry> =
		getEntries(localDate(now), now).filter { it.done == null }

	// Returns the entries that are due on the given date. Today also has the
	// latest entry of a task if it's still open from an earlier date.
	fun getEntries(
		day: Long,
		now: Long = System.currentTimeMillis()
	): List<Entry> {
		val today = localDate(now)
		try {
			db.inTransaction { addDueEntries(today) }
		} catch (_: SQLiteException) {
			// Without free storage, show at least what is already there.
		}
		val entries = queryEntries(
			"""SELECT e.$ENTRIES_ID, t.$TASKS_ID, t.$TASKS_TEXT, e.$ENTRIES_DUE, e.$ENTRIES_DONE
				FROM $TASKS t JOIN $ENTRIES e ON e.$ENTRIES_TASK = t.$TASKS_ID
				WHERE e.$ENTRIES_DUE = (SELECT MAX($ENTRIES_DUE) FROM $ENTRIES
					WHERE $ENTRIES_TASK = t.$TASKS_ID AND $ENTRIES_DUE <= ?1)
				AND (e.$ENTRIES_DUE = ?1 OR (?1 = ?2 AND e.$ENTRIES_DONE IS NULL))
				ORDER BY e.$ENTRIES_DONE, t.$TASKS_ID DESC""",
			day, today
		)
		if (day <= today) return entries
		return entries + queryEntries(
			"""SELECT 0, $TASKS_ID, $TASKS_TEXT, ?1, NULL FROM $TASKS
				WHERE $TASKS_NEXT <= ?1
				AND (?1 - $TASKS_NEXT) % ($TASKS_INTERVAL * $DAY) = 0
				ORDER BY $TASKS_ID DESC""",
			day
		)
	}

	private fun queryEntries(sql: String, vararg args: Long): List<Entry> =
		db.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use {
			buildList {
				while (it.moveToNext()) add(
					Entry(
						it.getLong(0),
						it.getLong(1),
						it.getString(2),
						it.getLong(3),
						if (it.isNull(4)) null else it.getLong(4)
					)
				)
			}
		}

	// Returns the due dates in the given range that have a checked entry.
	fun getDoneDates(from: Long, to: Long): List<Long> = db.rawQuery(
		"""SELECT DISTINCT $ENTRIES_DUE FROM $ENTRIES
			WHERE $ENTRIES_DUE >= ? AND $ENTRIES_DUE < ?
			AND $ENTRIES_DONE IS NOT NULL""",
		arrayOf(from.toString(), to.toString())
	).use {
		buildList {
			while (it.moveToNext()) add(it.getLong(0))
		}
	}

	// Adds an entry for every date that was reached since the last call.
	private fun addDueEntries(today: Long) {
		val tasks = db.rawQuery(
			"""SELECT $TASKS_ID, $TASKS_INTERVAL, $TASKS_NEXT FROM $TASKS
				WHERE $TASKS_NEXT <= ?""",
			arrayOf(today.toString())
		).use {
			buildList {
				while (it.moveToNext()) {
					add(Triple(it.getLong(0), it.getLong(1) * DAY, it.getLong(2)))
				}
			}
		}
		for ((id, interval, next) in tasks) {
			var due = next
			while (due <= today) {
				db.insertEntry(id, due)
				due += interval
			}
			db.update(
				TASKS, ContentValues().apply { put(TASKS_NEXT, due) },
				WHERE_TASK, arrayOf(id.toString())
			)
		}
		// An open one-time task isn't bound to a date. It moves along with
		// today until it's checked.
		db.execSQL(
			"""UPDATE OR IGNORE $ENTRIES SET $ENTRIES_DUE = ?1
				WHERE $ENTRIES_DONE IS NULL AND $ENTRIES_DUE != ?1
				AND $ENTRIES_TASK IN (SELECT $TASKS_ID FROM $TASKS WHERE $TASKS_INTERVAL = 0)
				AND $ENTRIES_DUE = (SELECT MAX(l.$ENTRIES_DUE) FROM $ENTRIES l
					WHERE l.$ENTRIES_TASK = $ENTRIES.$ENTRIES_TASK)""",
			arrayOf<Any>(today)
		)
	}

	// The entry can already exist if the clock was set back.
	private fun SQLiteDatabase.insertEntry(taskId: Long, due: Long) {
		insertWithOnConflict(ENTRIES, null, ContentValues().apply {
			put(ENTRIES_TASK, taskId)
			put(ENTRIES_DUE, due)
		}, SQLiteDatabase.CONFLICT_IGNORE)
	}

	private fun lastDue(taskId: Long, today: Long): Long? = db.rawQuery(
		"""SELECT MAX($ENTRIES_DUE) FROM $ENTRIES
			WHERE $ENTRIES_TASK = ? AND $ENTRIES_DUE <= ?""",
		arrayOf(taskId.toString(), today.toString())
	).use {
		if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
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
					$TASKS_INTERVAL INTEGER NOT NULL DEFAULT 0
						CHECK ($TASKS_INTERVAL IN (0, 1, 7, 30)),
					$TASKS_NEXT DATE)"""
			)
			db.execSQL(
				"""CREATE TABLE $ENTRIES (
					$ENTRIES_ID INTEGER PRIMARY KEY AUTOINCREMENT,
					$ENTRIES_TASK INTEGER NOT NULL REFERENCES $TASKS($TASKS_ID) ON DELETE CASCADE,
					$ENTRIES_DUE DATE NOT NULL,
					$ENTRIES_DONE TIMESTAMP,
					UNIQUE ($ENTRIES_TASK, $ENTRIES_DUE))"""
			)
			db.execSQL("CREATE INDEX entries_by_due ON $ENTRIES ($ENTRIES_DUE)")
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
		private const val SCHEMA_VERSION = 3

		const val FILE_NAME = "tasks.db"
		const val TASKS = "tasks"
		const val TASKS_ID = BaseColumns._ID
		const val TASKS_TEXT = "text"
		const val TASKS_INTERVAL = "interval_days"
		private const val WHERE_TASK = "$TASKS_ID = ?"
		// The first due date that has no entry yet.
		private const val TASKS_NEXT = "next_due"

		const val ENTRIES = "entries"
		private const val ENTRIES_ID = BaseColumns._ID
		private const val ENTRIES_TASK = "fk_task"
		private const val ENTRIES_DUE = "due"
		private const val ENTRIES_DONE = "done"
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

private fun Cursor.toTask(): Task = Task(
	getLong(getColumnIndexOrThrow(Database.TASKS_ID)),
	getString(getColumnIndexOrThrow(Database.TASKS_TEXT)),
	Recurrence.entries.first {
		it.days == getInt(getColumnIndexOrThrow(Database.TASKS_INTERVAL))
	}
)
