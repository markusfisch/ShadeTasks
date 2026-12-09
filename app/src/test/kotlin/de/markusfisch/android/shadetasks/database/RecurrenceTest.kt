package de.markusfisch.android.shadetasks.database

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecurrenceTest {
	@Test
	fun dailyUsesLatestDateAndStartsOnAnchor() {
		val start = date(2026, 12, 2)
		assertNull(Recurrence.DAILY.intervalStart(start, date(2026, 12, 1)))
		assertEquals(start, Recurrence.DAILY.intervalStart(start, start))
		assertEquals(date(2026, 12, 8), Recurrence.DAILY.intervalStart(start, date(2026, 12, 8)))
	}

	@Test
	fun weeklyKeepsTheOriginalWeekday() {
		assertEquals(
			date(2026, 11, 1),
			Recurrence.WEEKLY.intervalStart(date(2026, 10, 25), date(2026, 11, 4))
		)
	}

	@Test
	fun thirtyDaysUsesFixedIntervalsAcrossMonths() {
		val start = date(2028, 1, 31)
		assertEquals(start, Recurrence.EVERY_30_DAYS.intervalStart(start, date(2028, 2, 29)))
		assertEquals(
			date(2028, 3, 1),
			Recurrence.EVERY_30_DAYS.intervalStart(start, date(2028, 3, 30))
		)
		assertEquals(
			date(2028, 3, 31),
			Recurrence.EVERY_30_DAYS.intervalStart(start, date(2028, 3, 31))
		)
	}

	private fun date(year: Int, month: Int, day: Int) =
		Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
			clear()
			set(year, month - 1, day)
		}.timeInMillis
}
