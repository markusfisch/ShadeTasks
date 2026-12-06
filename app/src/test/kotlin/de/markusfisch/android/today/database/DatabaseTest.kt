package de.markusfisch.android.today.database

import android.database.sqlite.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseTest {
	private lateinit var defaultTimeZone: TimeZone

	@Before
	fun setUp() {
		defaultTimeZone = TimeZone.getDefault()
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
		RuntimeEnvironment.getApplication().deleteDatabase(Database.FILE_NAME)
	}

	@After
	fun tearDown() {
		TimeZone.setDefault(defaultTimeZone)
	}

	@Test
	fun oneTimeTaskIsAvailableFromCreationUntilChecked() {
		val db = database()
		val id = db.insertTask("Call back", now = at(2, 9))
		assertTrue(onDay(db, 1).isEmpty())
		assertEquals(id, onDay(db, 2).single().id)
		assertEquals(id, onDay(db, 4).single().id)
		assertEquals(id, db.getOpenTasks(at(20, 12)).single().id)

		val done = completionTime(at(5), at(20, 12))
		assertTrue(db.markDone(id, Recurrence.NONE, null, done))
		assertTrue(db.getOpenTasks(at(20, 12)).isEmpty())
		assertEquals(done, onDay(db, 4).single().done)
		assertTrue(db.reopen(onDay(db, 4).single()))
		assertNull(onDay(db, 4).single().done)
	}

	@Test
	fun weeklyTaskCanBeCheckedOnceOnAnyDayOfItsInterval() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.WEEKLY)
		val start = localDate(at(2))
		for (day in 2..8) {
			assertEquals(start, onDay(db, day).single().intervalStart)
		}
		assertTrue(db.markDone(id, Recurrence.WEEKLY, start, at(7, 11)))
		assertFalse(db.markDone(id, Recurrence.WEEKLY, start, at(8, 11)))
		assertTrue(db.getOpenTasks(at(8, 12)).isEmpty())
		assertTrue(onDay(db, 6).isEmpty())
		assertEquals(at(7, 11), onDay(db, 7).single().done)
		assertEquals(id, db.getOpenTasks(at(9, 12)).single().id)
		assertEquals(localDate(at(9)), db.getOpenTasks(at(9, 12)).single().intervalStart)
	}

	@Test
	fun changingRuleKeepsHistoryAndUndoRemovesOnlyTheSelectedCompletion() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, Recurrence.DAILY, localDate(at(3)), at(3, 10)))
		assertTrue(db.markDone(id, Recurrence.DAILY, localDate(at(4)), at(4, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.WEEKLY))
		assertTrue(db.reopen(onDay(db, 3).single()))
		assertTrue(onDay(db, 3).isEmpty())
		assertEquals(at(4, 10), onDay(db, 4).single().done)
	}

	@Test
	fun switchingBetweenOneTimeAndRecurringPreservesCompletions() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9))
		assertTrue(db.markDone(id, Recurrence.NONE, null, at(3, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.WEEKLY))
		assertNull(db.getTask(id)?.done)
		assertTrue(db.getOpenTasks(at(4, 12)).isEmpty())
		assertTrue(db.updateTask(id, "Stretch", Recurrence.NONE))
		assertEquals(id, db.getOpenTasks(at(4, 12)).single().id)
		assertEquals(at(3, 10), onDay(db, 3).single { it.done != null }.done)
	}

	@Test
	fun textOnlyUpdatePreservesTheCurrentRule() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.DAILY)
		assertTrue(db.updateTask(id, "Stretch", Recurrence.WEEKLY))
		assertTrue(db.updateTask(id, "New text", null))
		assertEquals(Recurrence.WEEKLY, db.getTask(id)?.recurrence)
		assertEquals("New text", db.getTask(id)?.text)
	}

	@Test
	fun upgradesEachPreviousSchemaWithoutLosingHistoryOrReusingTaskIds() {
		for (version in 1..3) {
			val context = RuntimeEnvironment.getApplication()
			context.deleteDatabase(Database.FILE_NAME)
			context.openOrCreateDatabase(Database.FILE_NAME, 0, null).use { legacy ->
				createLegacyDatabase(legacy, version)
			}
			val db = database()
			assertEquals(at(3, 11), db.getTask(1)?.done)
			assertEquals(
				if (version == 1) Recurrence.NONE else Recurrence.EVERY_30_DAYS,
				db.getTask(2)?.recurrence
			)
			assertEquals(
				if (version == 1) listOf(at(3, 11)) else listOf(at(3, 11), at(4, 11)),
				db.getDoneTimestamps(at(2), at(5)).sorted()
			)
			assertTrue(db.insertTask("New task") > 3L)
			db.removeTask(2)
			assertEquals(listOf(at(3, 11)), db.getDoneTimestamps(at(2), at(5)))
		}
	}

	private fun createLegacyDatabase(db: SQLiteDatabase, version: Int) {
		db.execSQL(
			"""CREATE TABLE tasks (_id INTEGER PRIMARY KEY AUTOINCREMENT,
				text TEXT NOT NULL, created INTEGER NOT NULL, done INTEGER)"""
		)
		db.execSQL("CREATE INDEX tasks_done ON tasks (done)")
		db.execSQL("INSERT INTO tasks VALUES (1, 'Once', ${at(2, 9)}, ${at(3, 11)})")
		db.execSQL("INSERT INTO tasks VALUES (2, 'Repeat', ${at(2, 9)}, NULL)")
		db.execSQL("INSERT INTO tasks VALUES (3, 'Removed', ${at(2, 9)}, NULL)")
		db.execSQL("DELETE FROM tasks WHERE _id = 3")
		if (version >= 2) {
			db.execSQL("ALTER TABLE tasks ADD COLUMN recurrence TEXT NOT NULL DEFAULT 'NONE'")
			db.execSQL("ALTER TABLE tasks ADD COLUMN start_date INTEGER")
			db.execSQL("UPDATE tasks SET recurrence = 'MONTHLY', start_date = ${at(2)} WHERE _id = 2")
			db.execSQL(
				"""CREATE TABLE completions (task_id INTEGER NOT NULL REFERENCES tasks(_id)
					ON DELETE CASCADE, due_date INTEGER NOT NULL, done INTEGER NOT NULL,
					PRIMARY KEY (task_id, due_date))"""
			)
			db.execSQL("CREATE INDEX completions_done ON completions (done)")
			db.execSQL("INSERT INTO completions VALUES (2, ${at(2)}, ${at(4, 11)})")
		}
		if (version >= 3) {
			db.execSQL("ALTER TABLE tasks ADD COLUMN done_due_date INTEGER")
		}
		db.version = version
	}

	private fun database() = Database(RuntimeEnvironment.getApplication())

	private fun onDay(db: Database, day: Int) = db.getTasksForDay(at(day), at(day + 1), at(20, 12))

	private fun at(day: Int, hour: Int = 0) = Calendar.getInstance().run {
		clear()
		set(2026, Calendar.DECEMBER, day, hour, 0)
		timeInMillis
	}
}
