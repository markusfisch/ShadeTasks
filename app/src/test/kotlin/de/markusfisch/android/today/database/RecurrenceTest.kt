package de.markusfisch.android.today.database

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecurrenceTest {
	@Test
	fun dailyUsesLatestDateAndStartsOnAnchor() {
		val start = date(2026, 12, 2)
		assertNull(Recurrence.DAILY.latestDue(start, date(2026, 12, 1)))
		assertEquals(start, Recurrence.DAILY.latestDue(start, start))
		assertEquals(date(2026, 12, 8), Recurrence.DAILY.latestDue(start, date(2026, 12, 8)))
	}

	@Test
	fun weeklyKeepsTheOriginalWeekday() {
		assertEquals(
			date(2026, 11, 1),
			Recurrence.WEEKLY.latestDue(date(2026, 10, 25), date(2026, 11, 4))
		)
	}

	@Test
	fun monthlyUsesMonthEndAndRestoresOriginalDay() {
		val start = date(2028, 1, 31)
		assertEquals(start, Recurrence.MONTHLY.latestDue(start, date(2028, 2, 28)))
		assertEquals(
			date(2028, 2, 29),
			Recurrence.MONTHLY.latestDue(start, date(2028, 3, 30))
		)
		assertEquals(
			date(2028, 3, 31),
			Recurrence.MONTHLY.latestDue(start, date(2028, 3, 31))
		)
	}

	private fun date(year: Int, month: Int, day: Int) =
		Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
			clear()
			set(year, month - 1, day)
		}.timeInMillis
}
