package de.markusfisch.android.today.database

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
	fun laterCompletionDoesNotHideDueDateAfterChangingRecurrence() {
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, localDate(at(3, 0)), at(3, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.WEEKLY, at(4, 9)))

		val due = localDate(at(2, 0))
		assertEquals(due, db.getOpenTasks(at(4, 10)).single().dueDate)
		assertEquals(due, db.getTasksForDay(at(4, 0), at(5, 0), at(4, 10)).single().dueDate)
		assertTrue(db.markDone(id, due, at(4, 11)))
		assertTrue(db.getOpenTasks(at(4, 12)).isEmpty())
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
	fun doneTaskThatStopsRepeatingStaysDone() {
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, localDate(at(4, 0)), at(4, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.NONE, at(4, 11)))
		assertEquals(at(4, 10), db.getTask(id)?.done)
		assertTrue(db.getOpenTasks(at(4, 12)).isEmpty())
		assertEquals(
			listOf(id),
			db.getTasksForDay(at(4, 0), at(5, 0), at(4, 12)).map { it.id }
		)
	}

	@Test
	fun resumingRecurrenceRestoresTheOriginalCompletion() {
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.WEEKLY)
		val due = localDate(at(2, 0))
		val done = at(4, 10)
		assertTrue(db.markDone(id, due, done))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.NONE, at(4, 11)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.WEEKLY, at(4, 12)))

		val row = db.getTasksForDay(at(4, 0), at(5, 0), at(4, 13)).single()
		assertEquals(done, row.done)
		assertEquals(due, row.dueDate)
		assertTrue(db.getOpenTasks(at(4, 13)).isEmpty())
	}

	@Test
	fun openTaskThatStopsRepeatingStaysOpen() {
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, localDate(at(3, 0)), at(3, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.NONE, at(4, 11)))
		assertNull(db.getTask(id)?.done)
		assertEquals(listOf(id), db.getOpenTasks(at(4, 12)).map { it.id })
		assertEquals(
			listOf(id),
			db.getTasksForDay(at(3, 0), at(4, 0), at(4, 12)).map { it.id }
		)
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
	fun taskCheckedOnPastDayStaysOnThatDay() {
		val once = db.insertTask("Call back", now = at(2, 9))
		val daily = db.insertTask("Water plants", at(2, 9), Recurrence.DAILY)
		val now = at(4, 10)
		val done = completionTime(at(3, 0), now)
		assertTrue(db.markDone(once, now = done))
		assertTrue(db.markDone(daily, localDate(at(2, 0)), done))
		val tasks = db.getTasksForDay(at(2, 0), at(3, 0), now)
		assertEquals(setOf(once, daily), tasks.map { it.id }.toSet())
		assertTrue(tasks.all { it.done == at(3, 0) - 1000L })
	}

	// Returns a timestamp in December 2026.
	private fun at(day: Int, hour: Int) = Calendar.getInstance().run {
		clear()
		set(2026, Calendar.DECEMBER, day, hour, 0)
		timeInMillis
	}
}
