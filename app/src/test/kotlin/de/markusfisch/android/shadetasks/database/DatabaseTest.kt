package de.markusfisch.android.shadetasks.database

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
import java.time.OffsetDateTime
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
	fun completionsOnlyHideTheirOwnTaskAndInterval() {
		val db = database()
		val daily = db.insertTask("Water plants", at(2, 9), Recurrence.DAILY)
		val weekly = db.insertTask("Stretch", at(2, 9), Recurrence.WEEKLY)
		val monthly = db.insertTask("Backup", at(2, 9), Recurrence.EVERY_30_DAYS)
		// The daily completion falls into the intervals of the other
		// tasks, but must not hide them.
		assertTrue(db.markDone(daily, Recurrence.DAILY, localDate(at(3)), at(3, 10)))
		assertTrue(db.markDone(weekly, Recurrence.WEEKLY, localDate(at(2)), at(2, 10)))
		assertEquals(monthly, db.getOpenTasks(at(3, 12)).single().id)
		assertEquals(
			listOf(daily, monthly),
			db.getOpenTasks(at(4, 12)).map { it.id }.sorted()
		)
		assertEquals(
			listOf(daily, weekly, monthly),
			db.getOpenTasks(at(9, 12)).map { it.id }.sorted()
		)
	}

	@Test
	fun intervalsDoNotShiftWhenTheTimeZoneChanges() {
		TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
		val db = database()
		// Created on a Sunday evening in Berlin, which is already Monday
		// in Tokyo.
		val created = time("2026-12-06T20:00:00+01:00")
		val id = db.insertTask("Plan the week", created, Recurrence.WEEKLY)
		val sunday = localDate(time("2026-12-13T10:00:00+01:00"))
		assertTrue(db.markDone(id, Recurrence.WEEKLY, sunday, time("2026-12-13T10:00:00+01:00")))

		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
		assertTrue(db.getOpenTasks(time("2026-12-15T12:00:00+09:00")).isEmpty())
		assertEquals(
			localDate(time("2026-12-20T12:00:00+09:00")),
			db.getOpenTasks(time("2026-12-20T12:00:00+09:00")).single().intervalStart
		)
	}

	@Test
	fun changingRuleKeepsHistoryAndUndoRemovesOnlyTheSelectedCompletion() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, Recurrence.DAILY, localDate(at(3)), at(3, 10)))
		assertTrue(db.markDone(id, Recurrence.DAILY, localDate(at(4)), at(4, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.WEEKLY, at(4, 12)))
		assertTrue(db.reopen(onDay(db, 3).single()))
		assertTrue(onDay(db, 3).isEmpty())
		assertEquals(at(4, 10), onDay(db, 4).single().done)
	}

	@Test
	fun switchingBetweenOneTimeAndRecurringPreservesCompletions() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9))
		assertTrue(db.markDone(id, Recurrence.NONE, null, at(3, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.WEEKLY, at(4, 11)))
		assertNull(db.getTask(id)?.done)
		assertTrue(db.getOpenTasks(at(4, 12)).isEmpty())
		assertTrue(db.updateTask(id, "Stretch", Recurrence.NONE, at(4, 12)))
		assertTrue(db.getOpenTasks(at(4, 12)).isEmpty())
		assertEquals(at(3, 10), onDay(db, 3).single().done)
	}

	@Test
	fun checkedDailyTaskStaysDoneWhenItStopsRepeating() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, Recurrence.DAILY, localDate(at(3)), at(3, 10)))
		assertTrue(db.markDone(id, Recurrence.DAILY, localDate(at(4)), at(4, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.NONE, at(4, 12)))
		assertTrue(db.getOpenTasks(at(4, 12)).isEmpty())
		assertEquals(at(3, 10), onDay(db, 3).single().done)
		val task = onDay(db, 4).single()
		assertEquals(at(4, 10), task.done)
		assertTrue(db.reopen(task))
		assertEquals(id, db.getOpenTasks(at(4, 12)).single().id)
	}

	@Test
	fun openDailyTaskStaysOpenWhenItStopsRepeating() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.DAILY)
		assertTrue(db.markDone(id, Recurrence.DAILY, localDate(at(3)), at(3, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.NONE, at(4, 12)))
		assertEquals(id, db.getOpenTasks(at(4, 12)).single().id)
		assertEquals(at(3, 10), onDay(db, 3).single { it.done != null }.done)
	}

	@Test
	fun oneTimeTaskStartsRepeatingToday() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.WEEKLY, at(8, 9)))
		assertTrue(db.markDone(id, Recurrence.WEEKLY, localDate(at(8)), at(8, 10)))
		assertTrue(db.getOpenTasks(at(14, 12)).isEmpty())
		assertEquals(id, db.getOpenTasks(at(15, 12)).single().id)
	}

	@Test
	fun changingTheRuleKeepsTheWeekday() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.WEEKLY)
		assertTrue(db.updateTask(id, "Stretch", Recurrence.EVERY_30_DAYS, at(11, 9)))
		assertEquals(localDate(at(9)), db.getTask(id)?.startDate)
	}

	@Test
	fun taskDoneEarlierIsDueInTheNextIntervalOfAShorterRule() {
		val db = database()
		val id = db.insertTask("Stretch", at(2, 9), Recurrence.WEEKLY)
		assertTrue(db.markDone(id, Recurrence.WEEKLY, localDate(at(2)), at(3, 10)))
		assertTrue(db.updateTask(id, "Stretch", Recurrence.DAILY, at(5, 9)))
		assertTrue(db.getOpenTasks(at(5, 12)).isEmpty())
		assertEquals(id, db.getOpenTasks(at(6, 12)).single().id)
	}

	// Runs every sequence of two rule changes on a task with different
	// completions. None of them may change whether the task is open today.
	@Test
	fun changingTheRuleNeverChangesTodaysState() {
		val now = at(12, 12)
		val rules = Recurrence.entries
		val histories = listOf(
			emptyList(), listOf(12), listOf(11), listOf(10), listOf(3),
			listOf(11, 12), listOf(3, 10)
		)
		for (first in rules) for (second in rules) for (third in rules) {
			for (history in histories) {
				val case = "$first, $second, $third, done on $history"
				val db = database()
				val id = db.insertTask("Stretch", at(2, 9), first)
				history.forEach { day ->
					val start = db.getTask(id)?.intervalStart(localDate(at(day)))
					db.markDone(id, first, start, at(day, 10))
				}
				val open = db.getOpenTasks(now).size
				val done = db.getDoneTimestamps(at(1), at(20)).sorted()

				for (rule in listOf(second, third)) {
					assertTrue(case, db.updateTask(id, "Stretch", rule, now))
					assertEquals(case, open, db.getOpenTasks(now).size)
					assertEquals(
						case, done, db.getDoneTimestamps(at(1), at(20)).sorted()
					)
					for (day in 1..12) {
						val rows = db.getTasksForDay(at(day), at(day + 1), now)
						assertTrue("$case, day $day: $rows", rows.size <= 1)
					}
				}

				if (open == 0) {
					val last = (1..12).flatMap {
						db.getTasksForDay(at(it), at(it + 1), now)
					}.last { it.done != null }
					assertTrue(case, db.reopen(last, now))
					assertEquals(case, id, db.getOpenTasks(now).single().id)
				}
				db.removeTask(id)
			}
		}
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

	private fun time(iso: String) = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

	private fun database() = Database(RuntimeEnvironment.getApplication())

	private fun onDay(db: Database, day: Int) = db.getTasksForDay(at(day), at(day + 1), at(20, 12))

	private fun at(day: Int, hour: Int = 0) = Calendar.getInstance().run {
		clear()
		set(2026, Calendar.DECEMBER, day, hour, 0)
		timeInMillis
	}
}
