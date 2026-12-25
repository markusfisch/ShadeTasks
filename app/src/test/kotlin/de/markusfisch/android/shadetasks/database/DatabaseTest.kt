package de.markusfisch.android.shadetasks.database

import android.database.sqlite.SQLiteDatabase
import de.markusfisch.android.shadetasks.CALL_BACK
import de.markusfisch.android.shadetasks.STRETCH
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
		TimeZone.setDefault(TimeZone.getTimeZone(UTC))
		RuntimeEnvironment.getApplication().deleteDatabase(Database.FILE_NAME)
	}

	@After
	fun tearDown() {
		TimeZone.setDefault(defaultTimeZone)
	}

	@Test
	fun missedRecurringTaskIsListedFromItsFirstDueDate() {
		val db = database()
		db.insertTask(STRETCH, at(2, 9), Recurrence.WEEKLY)
		val today = at(20, 12)
		assertEquals(
			(2..20).toList(),
			(1..20).filter { db.getEntries(date(it), today).isNotEmpty() }
		)
		// Missed dates don't pile up. Every day has the latest one only.
		assertEquals(date(9), db.getEntries(date(15), today).single().due)
		assertEquals(date(16), db.getEntries(date(20), today).single().due)
		assertEquals(date(16), db.getOpenEntries(today).single().due)
		assertEquals(
			listOf(23, 30),
			(21..31).filter { db.getEntries(date(it), today).isNotEmpty() }
		)
	}

	@Test
	fun everyEntryCanBeCheckedAndUncheckedAtAnyTime() {
		val db = database()
		db.insertTask(STRETCH, at(2, 9), Recurrence.DAILY)
		val today = at(12, 12)
		for (day in 2..12) {
			val others = (2..12).filter { it != day }
				.flatMap { db.getEntries(date(it), today) }
			repeat(2) {
				val entry = db.getEntries(date(day), today).single()
				assertNull(entry.done)
				assertTrue(db.check(entry.taskId, entry.due, at(day, 12)))
				assertFalse(db.check(entry.taskId, entry.due, at(day, 12)))
				assertEquals(
					entry.copy(done = at(day, 12)),
					db.getEntries(date(day), today).single()
				)
				assertEquals(listOf(date(day)), db.getDoneDates(date(1), date(31)))
				assertTrue(db.uncheck(entry.taskId, entry.due))
				assertFalse(db.uncheck(entry.taskId, entry.due))
			}
			assertEquals(
				others,
				(2..12).filter { it != day }
					.flatMap { db.getEntries(date(it), today) }
			)
		}
	}

	@Test
	fun lateCheckIsListedOnItsDayAndKeepsTheWeekday() {
		val db = database()
		db.insertTask(STRETCH, at(2, 9), Recurrence.WEEKLY)
		checkLatest(db, at(11, 10))
		assertEquals(at(11, 10), db.getEntries(date(11), at(11, 12)).single().done)
		assertTrue(db.getOpenEntries(at(15, 12)).isEmpty())
		assertTrue(db.getEntries(date(15), at(15, 12)).isEmpty())
		assertTrue(db.getEntries(date(9), at(15, 12)).isEmpty())
		assertEquals(at(11, 10), db.getEntries(date(11), at(15, 12)).single().done)
		assertEquals(listOf(date(11)), db.getDoneDates(date(1), date(31)))
		assertNull(db.getEntries(date(2), at(15, 12)).single().done)
		assertEquals(date(16), db.getOpenEntries(at(16, 12)).single().due)
	}

	@Test
	fun openOneTimeTaskIsListedOnEveryDayUntilToday() {
		val db = database()
		val id = db.insertTask(CALL_BACK, at(2, 9))
		val today = at(8, 12)
		fun listed() = (1..31).filter {
			db.getEntries(date(it), today).isNotEmpty()
		}
		val entry = Entry(id, CALL_BACK, date(2))
		assertEquals((2..8).toList(), listed())
		for (day in 2..8) {
			assertEquals(entry, db.getEntries(date(day), today).single())
		}

		// Add the completion on a day in between.
		assertTrue(db.check(id, entry.due, at(5, 12)))
		assertEquals(listOf(5), listed())
		assertEquals(
			entry.copy(done = at(5, 12)),
			db.getEntries(date(5), today).single()
		)
		assertEquals(listOf(date(5)), db.getDoneDates(date(1), date(31)))
		assertTrue(db.getOpenEntries(today).isEmpty())

		assertTrue(db.uncheck(id, entry.due))
		assertEquals((2..8).toList(), listed())
	}

	@Test
	fun tasksDoNotAffectEachOther() {
		val db = database()
		val daily = db.insertTask("Water plants", at(2, 9), Recurrence.DAILY)
		val weekly = db.insertTask(STRETCH, at(2, 9), Recurrence.WEEKLY)
		val once = db.insertTask(CALL_BACK, at(2, 9))
		val entry = db.getOpenEntries(at(2, 10)).single { it.taskId == weekly }
		assertTrue(db.check(entry.taskId, entry.due, at(2, 10)))
		assertEquals(
			listOf(once, daily),
			db.getOpenEntries(at(8, 12)).map { it.taskId }
		)
		assertEquals(
			listOf(once, weekly, daily),
			db.getOpenEntries(at(9, 12)).map { it.taskId }
		)
		db.removeTask(daily)
		assertEquals(
			listOf(once, weekly),
			db.getEntries(date(2), at(9, 12)).map { it.taskId }
		)
	}

	@Test
	fun dueDatesDoNotShiftWhenTheTimeZoneChanges() {
		TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
		val db = database()
		// Created on a Sunday evening in Berlin, which is already Monday
		// in Tokyo.
		db.insertTask("Plan the week", at(6, 20), Recurrence.WEEKLY)
		checkLatest(db, at(13) + 30 * 60 * 1000L)

		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
		assertTrue(db.getOpenEntries(at(15, 12)).isEmpty())
		TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
		assertTrue(db.getOpenEntries(at(15, 12)).isEmpty())
		assertEquals(date(20), db.getOpenEntries(at(20, 12)).single().due)
	}

	@Test
	fun dailyTaskStillWorksAfterTheClockWasAheadForAWhile() {
		val db = database()
		db.insertTask(STRETCH, at(2, 9), Recurrence.DAILY)
		db.getOpenEntries(at(30, 12))
		for (day in 3..6) {
			assertEquals(date(day), db.getOpenEntries(at(day, 12)).single().due)
			checkLatest(db, at(day, 12))
			assertTrue(db.getOpenEntries(at(day, 13)).isEmpty())
		}
	}

	@Test
	fun checkedEntrySurvivesWhenItsDateIsReachedAgain() {
		val db = database()
		val id = db.insertTask(STRETCH, at(3, 9), Recurrence.DAILY)
		checkLatest(db, at(5, 9))
		// The date goes back and the new rules make the 5th due once more.
		assertTrue(db.updateTask(id, STRETCH, Recurrence.WEEKLY, at(4, 20)))
		assertTrue(db.updateTask(id, STRETCH, Recurrence.DAILY, at(4, 20)))
		assertTrue(db.getOpenEntries(at(5, 12)).isEmpty())
		assertEquals(at(5, 9), db.getEntries(date(5), at(5, 12)).single().done)
	}

	@Test
	fun oneTimeTaskStartsRepeatingToday() {
		val db = database()
		val id = db.insertTask(STRETCH, at(2, 9))
		assertTrue(db.updateTask(id, STRETCH, Recurrence.WEEKLY, at(8, 9)))
		checkLatest(db, at(8, 10))
		assertTrue(db.getOpenEntries(at(14, 12)).isEmpty())
		assertEquals(date(15), db.getOpenEntries(at(15, 12)).single().due)
	}

	@Test
	fun newRuleAppliesFromTomorrow() {
		val db = database()
		val id = db.insertTask(STRETCH, at(2, 9), Recurrence.WEEKLY)
		checkLatest(db, at(3, 10))
		assertTrue(db.updateTask(id, STRETCH, Recurrence.DAILY, at(5, 9)))
		assertTrue(db.getOpenEntries(at(5, 12)).isEmpty())
		assertEquals(date(6), db.getOpenEntries(at(6, 12)).single().due)
	}

	@Test
	fun changingTheRuleKeepsTheTaskWhenTheDateWentBack() {
		val db = database()
		val now = at(9, 16)
		for (recurrence in Recurrence.entries) {
			val id = db.insertTask(STRETCH, at(10, 9), Recurrence.DAILY)
			assertTrue(db.updateTask(id, STRETCH, recurrence, now))
			assertEquals(recurrence, db.getTask(id)?.recurrence)
			assertEquals(
				listOf(Entry(id, STRETCH, date(9))),
				db.getOpenEntries(now)
			)
			db.removeTask(id)
		}
	}

	// Runs every sequence of two rule changes on a task with different
	// entries checked. None of them may change today or the past.
	@Test
	fun changingTheRuleNeverChangesTodayOrThePast() {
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
				val id = db.insertTask(STRETCH, at(2, 9), first)
				history.forEach { day ->
					db.getOpenEntries(at(day, 10)).singleOrNull()?.let {
						db.check(it.taskId, it.due, at(day, 10))
					}
				}
				fun days() = (1..12).map { db.getEntries(date(it), now) }
				val before = days()

				for (rule in listOf(second, third)) {
					assertTrue(case, db.updateTask(id, STRETCH, rule, now))
					assertEquals(case, before, days())
				}
				assertEquals(
					case,
					if (third == Recurrence.NONE) 0 else 1,
					(13..(12 + third.days)).count {
						db.getEntries(date(it), now).isNotEmpty()
					}
				)
				db.removeTask(id)
			}
		}
	}

	@Test
	fun textOnlyUpdatePreservesTheCurrentRule() {
		val db = database()
		val id = db.insertTask(STRETCH, at(2, 9), Recurrence.DAILY)
		assertTrue(db.updateTask(id, STRETCH, Recurrence.WEEKLY))
		val newText = "New text"
		assertTrue(db.updateTask(id, newText, null))
		assertEquals(Recurrence.WEEKLY, db.getTask(id)?.recurrence)
		assertEquals(newText, db.getTask(id)?.text)
	}

	@Test
	fun endingATaskClosesTheOpenEntryAndKeepsThePast() {
		val now = at(12, 12)
		for (recurrence in Recurrence.entries.filter { it != Recurrence.NONE }) {
			val case = recurrence.toString()
			val db = database()
			val id = db.insertTask(STRETCH, at(2, 9), recurrence)
			checkLatest(db, at(2, 10))
			// Repeats daily from the 6th on, but is never done again.
			assertTrue(db.updateTask(id, STRETCH, Recurrence.DAILY, at(5, 9)))
			fun past() = (1..11).map { db.getEntries(date(it), now) }
			val before = past()

			assertTrue(case, db.endTask(id, now))
			assertEquals(case, before, past())
			assertTrue(case, db.getOpenEntries(now).isEmpty())
			assertTrue(case, (12..31).all {
				db.getEntries(date(it), now).isEmpty() &&
						db.getOpenEntries(at(it, 12)).isEmpty()
			})
			assertEquals(case, listOf(date(2)), db.getDoneDates(date(1), date(31)))
			assertEquals(case, Recurrence.NONE, db.getTask(id)?.recurrence)
			db.removeTask(id)
		}
	}

	@Test
	fun entryDoneTodayCanBeReopenedAfterEnding() {
		val db = database()
		val id = db.insertTask(STRETCH, at(2, 9), Recurrence.DAILY)
		val now = at(5, 12)
		checkLatest(db, now)
		assertTrue(db.endTask(id, now))
		assertEquals(now, db.getEntries(date(5), now).single().done)
		assertTrue(db.uncheck(id, date(5)))
		assertEquals(date(5), db.getOpenEntries(now).single().due)
		assertTrue(db.getOpenEntries(at(6, 12)).isEmpty())
	}

	@Test
	fun endedTaskCanRepeatAgain() {
		val db = database()
		val id = db.insertTask(STRETCH, at(2, 9), Recurrence.DAILY)
		assertTrue(db.endTask(id, at(5, 12)))
		assertTrue(db.updateTask(id, STRETCH, Recurrence.DAILY, at(8, 9)))
		assertTrue(db.getOpenEntries(at(8, 12)).isEmpty())
		assertEquals(date(9), db.getOpenEntries(at(9, 12)).single().due)
	}

	@Test
	fun endingATaskWithoutAnyHistoryRemovesIt() {
		val db = database()
		val id = db.insertTask(STRETCH, at(2, 9), Recurrence.DAILY)
		assertTrue(db.endTask(id, at(2, 10)))
		assertNull(db.getTask(id))
		assertFalse(db.endTask(id, at(2, 10)))
	}

	@Test
	fun upgradeKeepsTasksAndCompletions() {
		val context = RuntimeEnvironment.getApplication()
		val file = context.getDatabasePath(Database.FILE_NAME)
		file.parentFile?.mkdirs()
		SQLiteDatabase.openOrCreateDatabase(file, null).use {
			it.execSQL(
				"""CREATE TABLE tasks (
					_id INTEGER PRIMARY KEY AUTOINCREMENT,
					text TEXT NOT NULL)"""
			)
			it.execSQL(
				"""CREATE TABLE rules (
					fk_task INTEGER NOT NULL REFERENCES tasks(_id) ON DELETE CASCADE,
					valid_from DATE NOT NULL,
					anchor DATE NOT NULL,
					interval_days INTEGER NOT NULL
						CHECK (interval_days IN (0, 1, 7, 30)),
					PRIMARY KEY (fk_task, valid_from))"""
			)
			it.execSQL(
				"""CREATE TABLE completions (
					fk_task INTEGER NOT NULL REFERENCES tasks(_id) ON DELETE CASCADE,
					due DATE NOT NULL,
					done TIMESTAMP NOT NULL,
					PRIMARY KEY (fk_task, due))"""
			)
			it.execSQL("INSERT INTO tasks VALUES (1, '$STRETCH')")
			it.execSQL("INSERT INTO rules VALUES (1, ${date(2)}, ${date(2)}, 1)")
			it.execSQL("INSERT INTO completions VALUES (1, ${date(2)}, ${at(2, 9)})")
			it.version = 3
		}

		val db = database()
		val now = at(3, 12)
		assertEquals(at(2, 9), db.getEntries(date(2), now).single().done)
		assertEquals(date(3), db.getOpenEntries(now).single().due)
		assertTrue(db.endTask(1, now))
		assertTrue(db.getOpenEntries(now).isEmpty())
	}

	private fun checkLatest(db: Database, now: Long) {
		val entry = db.getOpenEntries(now).single()
		assertTrue(db.check(entry.taskId, entry.due, now))
	}

	private fun database() = Database(RuntimeEnvironment.getApplication())

	private fun date(day: Int) = localDate(2026, Calendar.DECEMBER, day)

	private fun at(day: Int, hour: Int = 0) = Calendar.getInstance().run {
		clear()
		set(2026, Calendar.DECEMBER, day, hour, 0)
		timeInMillis
	}
}
