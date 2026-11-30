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
		now: Long = System.currentTimeMillis()
	): Long = db.insert(TASKS, null, ContentValues().apply {
		put(TASKS_TEXT, text)
		put(TASKS_CREATED, now)
	})

	fun updateTaskText(id: Long, text: String): Boolean = db.update(
		TASKS,
		ContentValues().apply { put(TASKS_TEXT, text) },
		"$TASKS_ID = ?",
		arrayOf(id.toString())
	) > 0

	fun removeTask(id: Long) {
		db.delete(TASKS, "$TASKS_ID = ?", arrayOf(id.toString()))
	}

	// Only open tasks can be marked done so a stale intent can't
	// overwrite the original completion time.
	fun markDone(
		id: Long,
		now: Long = System.currentTimeMillis()
	): Boolean = db.update(
		TASKS,
		ContentValues().apply { put(TASKS_DONE, now) },
		"$TASKS_ID = ? AND $TASKS_DONE IS NULL",
		arrayOf(id.toString())
	) > 0

	fun reopen(id: Long): Boolean = db.update(
		TASKS,
		ContentValues().apply { putNull(TASKS_DONE) },
		"$TASKS_ID = ?",
		arrayOf(id.toString())
	) > 0

	fun getTask(id: Long): Task? = db.rawQuery(
		"SELECT * FROM $TASKS WHERE $TASKS_ID = ?",
		arrayOf(id.toString())
	).use {
		if (it.moveToFirst()) it.toTask() else null
	}

	fun countOpenTasks(): Int = db.rawQuery(
		"SELECT COUNT(*) FROM $TASKS WHERE $TASKS_DONE IS NULL",
		null
	).use {
		if (it.moveToFirst()) it.getInt(0) else 0
	}

	// Newest first.
	fun getOpenTasks(limit: Int): List<Task> = db.rawQuery(
		"""SELECT * FROM $TASKS
			WHERE $TASKS_DONE IS NULL
			ORDER BY $TASKS_CREATED DESC, $TASKS_ID DESC
			LIMIT $limit""",
		null
	).use { it.toTasks() }

	fun getTasksForDay(from: Long, to: Long): List<Task> = db.rawQuery(
		"""SELECT * FROM $TASKS
			WHERE ($TASKS_DONE >= ?1 AND $TASKS_DONE < ?2)
				OR ($TASKS_DONE IS NULL AND $TASKS_CREATED >= ?1 AND $TASKS_CREATED < ?2)
			ORDER BY $TASKS_DONE, $TASKS_CREATED DESC, $TASKS_ID DESC""",
		arrayOf(from.toString(), to.toString())
	).use { it.toTasks() }

	fun getDoneTimestamps(from: Long, to: Long): List<Long> = db.rawQuery(
		"""SELECT $TASKS_DONE FROM $TASKS
			WHERE $TASKS_DONE >= ? AND $TASKS_DONE < ?""",
		arrayOf(from.toString(), to.toString())
	).use {
		val list = ArrayList<Long>()
		while (it.moveToNext()) {
			list.add(it.getLong(0))
		}
		list
	}

	// Writes a standalone copy of all tasks. Copying the database file
	// directly isn't safe because of write-ahead logging.
	fun exportTo(out: OutputStream) {
		val file = File.createTempFile("export", ".db", cacheDir)
		try {
			file.delete()
			SQLiteDatabase.openOrCreateDatabase(file, null).use { dst ->
				dst.createTasks()
				dst.beginTransaction()
				try {
					db.rawQuery("SELECT * FROM $TASKS", null).use {
						while (it.moveToNext()) {
							dst.insert(TASKS, null, it.toContentValues())
						}
					}
					dst.setTransactionSuccessful()
				} finally {
					dst.endTransaction()
				}
			}
			file.inputStream().use { it.copyTo(out) }
		} finally {
			file.delete()
			File(file.path + "-journal").delete()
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
			src.use {
				val rows = try {
					src.rawQuery(
						"""SELECT $TASKS_ID, $TASKS_TEXT, $TASKS_CREATED,
							$TASKS_DONE FROM $TASKS""",
						null
					).use { c ->
						val list = ArrayList<ContentValues>()
						while (c.moveToNext()) {
							val text = normalizeTaskText(
								c.getString(1)
							) ?: continue
							list.add(c.toContentValues().apply {
								put(TASKS_TEXT, text)
							})
						}
						list
					}
				} catch (_: Exception) {
					return false
				}
				db.beginTransaction()
				try {
					db.delete(TASKS, null, null)
					rows.forEach { db.insert(TASKS, null, it) }
					db.setTransactionSuccessful()
				} finally {
					db.endTransaction()
				}
			}
			return true
		} finally {
			file.delete()
		}
	}

	private class OpenHelper(context: Context) :
		SQLiteOpenHelper(context, FILE_NAME, null, 1) {
		override fun onCreate(db: SQLiteDatabase) {
			db.createTasks()
		}

		override fun onUpgrade(
			db: SQLiteDatabase,
			oldVersion: Int,
			newVersion: Int
		) = Unit
	}

	companion object {
		const val FILE_NAME = "tasks.db"

		const val TASKS = "tasks"
		const val TASKS_ID = "_id"
		const val TASKS_TEXT = "text"
		const val TASKS_CREATED = "created"
		const val TASKS_DONE = "done"
	}
}

private fun SQLiteDatabase.createTasks() {
	execSQL(
		"""CREATE TABLE ${Database.TASKS} (
			${Database.TASKS_ID} INTEGER PRIMARY KEY AUTOINCREMENT,
			${Database.TASKS_TEXT} TEXT NOT NULL,
			${Database.TASKS_CREATED} INTEGER NOT NULL,
			${Database.TASKS_DONE} INTEGER)"""
	)
	execSQL(
		"""CREATE INDEX ${Database.TASKS}_${Database.TASKS_DONE}
			ON ${Database.TASKS} (${Database.TASKS_DONE})"""
	)
}

private fun Cursor.toTask(): Task {
	val doneIndex = getColumnIndexOrThrow(Database.TASKS_DONE)
	return Task(
		getLong(getColumnIndexOrThrow(Database.TASKS_ID)),
		getString(getColumnIndexOrThrow(Database.TASKS_TEXT)),
		getLong(getColumnIndexOrThrow(Database.TASKS_CREATED)),
		if (isNull(doneIndex)) null else getLong(doneIndex)
	)
}

private fun Cursor.toTasks(): List<Task> {
	val list = ArrayList<Task>()
	while (moveToNext()) {
		list.add(toTask())
	}
	return list
}

private fun Cursor.toContentValues() = ContentValues().apply {
	val doneIndex = getColumnIndexOrThrow(Database.TASKS_DONE)
	put(Database.TASKS_ID, getLong(getColumnIndexOrThrow(Database.TASKS_ID)))
	put(
		Database.TASKS_TEXT,
		getString(getColumnIndexOrThrow(Database.TASKS_TEXT))
	)
	put(
		Database.TASKS_CREATED,
		getLong(getColumnIndexOrThrow(Database.TASKS_CREATED))
	)
	if (isNull(doneIndex)) {
		putNull(Database.TASKS_DONE)
	} else {
		put(Database.TASKS_DONE, getLong(doneIndex))
	}
}
