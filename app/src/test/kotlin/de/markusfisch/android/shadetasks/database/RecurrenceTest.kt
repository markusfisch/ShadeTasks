package de.markusfisch.android.shadetasks.database

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecurrenceTest {
	@Test
	fun oneTimeTaskHasNoNextDate() {
		val due = date(2026, 12, 2)
		assertNull(Recurrence.NONE.next(due, due))
	}

	@Test
	fun nextDateIsAlwaysAfterTheGivenDay() {
		val due = date(2026, 12, 2)
		assertEquals(date(2026, 12, 3), Recurrence.DAILY.next(due, due))
		assertEquals(date(2026, 12, 9), Recurrence.WEEKLY.next(due, date(2026, 12, 8)))
		assertEquals(date(2026, 12, 16), Recurrence.WEEKLY.next(due, date(2026, 12, 9)))
	}

	@Test
	fun thirtyDaysUsesFixedIntervalsAcrossMonths() {
		val due = date(2028, 1, 31)
		assertEquals(date(2028, 3, 1), Recurrence.EVERY_30_DAYS.next(due, date(2028, 2, 29)))
		assertEquals(date(2028, 3, 31), Recurrence.EVERY_30_DAYS.next(due, date(2028, 3, 1)))
	}

	private fun date(year: Int, month: Int, day: Int) =
		Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
			clear()
			set(year, month - 1, day)
		}.timeInMillis
}
