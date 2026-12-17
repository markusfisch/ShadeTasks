package de.markusfisch.android.shadetasks.database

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
	fun recurringTaskIsListedOnEveryDateItWasDue() {
		val db = database()
		db.insertTask(STRETCH, at(2, 9), Recurrence.WEEKLY)
		val today = at(20, 12)
		assertEquals(
			listOf(2, 9, 16),
			(1..19).filter { db.getEntries(date(it), today).isNotEmpty() }
		)
		// Missed dates don't pile up. Today has the latest one only.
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
				assertTrue(db.check(entry.id, today))
				assertFalse(db.check(entry.id, today))
				assertEquals(
					entry.copy(done = today),
					db.getEntries(date(day), today).single()
				)
				assertEquals(listOf(date(day)), db.getDoneDates(date(1), date(31)))
				assertTrue(db.uncheck(entry.id))
				assertFalse(db.uncheck(entry.id))
			}
			assertEquals(
				others,
				(2..12).filter { it != day }
					.flatMap { db.getEntries(date(it), today) }
			)
		}
	}

	@Test
	fun lateCheckStaysOnTheDueDateAndKeepsTheWeekday() {
		val db = database()
		db.insertTask(STRETCH, at(2, 9), Recurrence.WEEKLY)
		checkLatest(db, at(11, 10))
		assertTrue(db.getOpenEntries(at(15, 12)).isEmpty())
		assertTrue(db.getEntries(date(15), at(15, 12)).isEmpty())
		assertEquals(at(11, 10), db.getEntries(date(9), at(15, 12)).single().done)
		assertNull(db.getEntries(date(2), at(15, 12)).single().done)
		assertEquals(date(16), db.getOpenEntries(at(16, 12)).single().due)
	}

	@Test
	fun openOneTimeTaskMovesAlongWithTodayUntilChecked() {
		val db = database()
		val id = db.insertTask(CALL_BACK, at(2, 9))
		assertEquals(date(2), db.getOpenEntries(at(2, 12)).single().due)
		val today = at(5, 12)
		assertEquals(id, db.getEntries(date(5), today).single().taskId)
		assertTrue(db.getEntries(date(2), today).isEmpty())
		assertTrue(db.getEntries(date(6), today).isEmpty())

		checkLatest(db, today)
		assertTrue(db.getOpenEntries(at(8, 12)).isEmpty())
		val entry = db.getEntries(date(5), at(8, 12)).single()
		assertEquals(today, entry.done)
		assertTrue(db.uncheck(entry.id))
		assertTrue(db.getEntries(date(5), at(8, 12)).isEmpty())
		assertEquals(date(8), db.getOpenEntries(at(8, 12)).single().due)
	}

	@Test
	fun tasksDoNotAffectEachOther() {
		val db = database()
		val daily = db.insertTask("Water plants", at(2, 9), Recurrence.DAILY)
		val weekly = db.insertTask(STRETCH, at(2, 9), Recurrence.WEEKLY)
		val once = db.insertTask(CALL_BACK, at(2, 9))
		val entry = db.getOpenEntries(at(2, 10)).single { it.taskId == weekly }
		assertTrue(db.check(entry.id, at(2, 10)))
		assertEquals(
			listOf(once, daily),
			db.getOpenEntries(at(8, 12)).map { it.taskId }
		)
		assertEquals(
			listOf(once, weekly, daily),
			db.getOpenEntries(at(9, 12)).map { it.taskId }
		)
		db.removeTask(daily)
		assertEquals(weekly, db.getEntries(date(2), at(9, 12)).single().taskId)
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
		assertEquals(listOf(date(13)), db.getDoneDates(date(1), date(31)))
		assertEquals(date(20), db.getOpenEntries(at(20, 12)).single().due)
	}

	@Test
	fun newOneTimeTaskIsOpenWhenTheDateGoesBack() {
		val db = database()
		val id = db.insertTask(CALL_BACK, at(4, 9))
		assertEquals(id, db.getOpenEntries(at(3, 20)).single().taskId)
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
						db.check(it.id, at(day, 10))
					}
				}
				fun days() = (1..12).map { db.getEntries(date(it), now) }
				fun ids() = days().flatten().map { it.id to it.done }.toSet()
				val today = days().last().map { it.id to it.done }
				val before = ids()

				for (rule in listOf(second, third)) {
					assertTrue(case, db.updateTask(id, STRETCH, rule, now))
					assertEquals(case, today, days().last().map { it.id to it.done })
					assertEquals(case, before, ids())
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

	private fun checkLatest(db: Database, now: Long) =
		assertTrue(db.check(db.getOpenEntries(now).single().id, now))

	private fun database() = Database(RuntimeEnvironment.getApplication())

	private fun date(day: Int) = localDate(2026, Calendar.DECEMBER, day)

	private fun at(day: Int, hour: Int = 0) = Calendar.getInstance().run {
		clear()
		set(2026, Calendar.DECEMBER, day, hour, 0)
		timeInMillis
	}
}
