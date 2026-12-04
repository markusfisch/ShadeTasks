package de.markusfisch.android.today.database

import android.database.sqlite.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseTest {
	private lateinit var defaultTimeZone: TimeZone
	private lateinit var db: Database

	@Before
	fun setUp() {
		defaultTimeZone = TimeZone.getDefault()
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
		val context = RuntimeEnvironment.getApplication()
		context.deleteDatabase(Database.FILE_NAME)
		db = Database(context)
	}

	@After
	fun tearDown() {
		TimeZone.setDefault(defaultTimeZone)
	}

	@Test
	fun doneTasksAreNotOpen() {
		val id = db.insertTask("Buy milk", now = at(2, 9))
		assertEquals(listOf(id), db.getOpenTasks(at(2, 10)).map { it.id })
		assertTrue(db.markDone(id, now = at(2, 11)))
		assertTrue(db.getOpenTasks(at(2, 12)).isEmpty())
	}

	@Test
	fun recurringTaskIsOpenAgainOnNextDue() {
		val id = db.insertTask("Water plants", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, localDate(at(2, 9)), at(2, 10)))
		assertTrue(db.getOpenTasks(at(2, 12)).isEmpty())
		assertEquals(
			localDate(at(3, 0)),
			db.getOpenTasks(at(3, 8)).single().dueDate
		)
	}

	@Test
	fun doneTaskThatStartsRepeatingIsNoLongerDone() {
		val id = db.insertTask("Stretch", now = at(2, 9))
		assertTrue(db.markDone(id, now = at(2, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.DAILY))
		assertNull(db.getTask(id)?.done)
		assertTrue(db.getDoneTimestamps(at(2, 0), at(3, 0)).isEmpty())
	}

	@Test
	fun changingRecurrenceKeepsStartDate() {
		val id = db.insertTask("Report", at(2, 9), Recurrence.WEEKLY)
		assertTrue(db.updateTask(id, "Report", Recurrence.MONTHLY, at(4, 9)))
		assertEquals(localDate(at(2, 9)), db.getTask(id)?.startDate)
	}

	@Test
	fun oneTimeTaskStartsRepeatingToday() {
		val id = db.insertTask("Report", now = at(2, 9))
		assertTrue(db.updateTask(id, "Report", Recurrence.WEEKLY, at(4, 9)))
		assertEquals(localDate(at(4, 9)), db.getTask(id)?.startDate)
	}

	@Test
	fun exportAndImportLeaveNoTemporaryFiles() {
		db.insertTask("Read", now = at(2, 9))
		val export = ByteArrayOutputStream()
		db.exportTo(export)
		assertTrue(db.importFrom(ByteArrayInputStream(export.toByteArray())))
		val cacheDir = RuntimeEnvironment.getApplication().cacheDir
		assertEquals(emptyList<String>(), cacheDir.list()?.toList().orEmpty())
	}

	@Test
	fun exportCanBeImported() {
		val id = db.insertTask("Water plants", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, localDate(at(2, 9)), at(2, 10)))
		val export = ByteArrayOutputStream()
		db.exportTo(export)
		db.removeTask(id)
		assertTrue(db.importFrom(ByteArrayInputStream(export.toByteArray())))
		assertEquals("Water plants", db.getTask(id)?.text)
		assertEquals(1, db.getDoneTimestamps(at(2, 0), at(3, 0)).size)
	}

	@Test
	fun importSkipsCompletionsOfSkippedTasks() {
		val file = File.createTempFile("source", ".db")
		file.delete()
		SQLiteDatabase.openOrCreateDatabase(file, null).use {
			it.execSQL(
				"""CREATE TABLE tasks (_id INTEGER PRIMARY KEY, text TEXT,
					created INTEGER, done INTEGER, recurrence TEXT,
					start_date INTEGER)"""
			)
			it.execSQL(
				"""CREATE TABLE completions (task_id INTEGER,
					due_date INTEGER, done INTEGER)"""
			)
			val start = localDate(at(2, 9))
			it.execSQL("INSERT INTO tasks VALUES (1, 'Read', 0, NULL, 'DAILY', $start)")
			it.execSQL("INSERT INTO tasks VALUES (2, '  ', 0, NULL, 'DAILY', $start)")
			it.execSQL("INSERT INTO completions VALUES (1, $start, ${at(2, 10)})")
			it.execSQL("INSERT INTO completions VALUES (2, $start, ${at(2, 10)})")
			it.execSQL("INSERT INTO completions VALUES (3, $start, ${at(2, 10)})")
			it.version = 2
		}
		try {
			assertTrue(file.inputStream().use { db.importFrom(it) })
		} finally {
			SQLiteDatabase.deleteDatabase(file)
		}
		assertEquals("Read", db.getTask(1)?.text)
		assertNull(db.getTask(2))
		assertEquals(1, db.getDoneTimestamps(at(2, 0), at(3, 0)).size)
	}

	// Returns a timestamp in December 2026.
	private fun at(day: Int, hour: Int) = Calendar.getInstance().run {
		clear()
		set(2026, Calendar.DECEMBER, day, hour, 0)
		timeInMillis
	}
}
