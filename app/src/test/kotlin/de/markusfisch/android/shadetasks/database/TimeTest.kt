package de.markusfisch.android.shadetasks.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.util.Calendar
import java.util.TimeZone

class TimeTest {
	private fun at(y: Int, m: Int, d: Int) =
		Calendar.getInstance().run {
			clear()
			set(y, m, d)
			timeInMillis
		}

	@Test
	fun monthStartWrapsYear() {
		assertEquals(
			at(2027, Calendar.JANUARY, 1),
			monthStart(2026, Calendar.DECEMBER, 1)
		)
	}

	@Test
	fun dayStartWrapsMonth() {
		assertEquals(
			at(2027, Calendar.JANUARY, 1),
			dayStart(2026, Calendar.DECEMBER, 31, 1)
		)
	}

	@Test
	fun dayEndDoesNotCarryForwardADaylightSavingGap() {
		val originalZone = TimeZone.getDefault()
		TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"))
		try {
			val month = Calendar.NOVEMBER
			val nextMidnight = Instant.parse("2018-11-05T02:00:00Z").toEpochMilli()
			assertEquals(nextMidnight, dayStart(2018, month, 5))
			assertEquals(nextMidnight, dayStart(2018, month, 4, 1))
		} finally {
			TimeZone.setDefault(originalZone)
		}
	}

	@Test
	fun monthEndDoesNotCarryForwardADaylightSavingGap() {
		val originalZone = TimeZone.getDefault()
		TimeZone.setDefault(TimeZone.getTimeZone("America/Asuncion"))
		try {
			val nextMonth = Instant.parse("2017-11-01T03:00:00Z").toEpochMilli()
			assertEquals(nextMonth, monthStart(2017, Calendar.NOVEMBER))
			assertEquals(nextMonth, monthStart(2017, Calendar.OCTOBER, 1))
		} finally {
			TimeZone.setDefault(originalZone)
		}
	}

	@Test
	fun completionTimeKeepsPastDays() {
		val end = at(2026, Calendar.DECEMBER, 5)
		assertEquals(end - 2000L, completionTime(end, end - 2000L))
		assertEquals(end - 1000L, completionTime(end, end))
		assertEquals(end - 1000L, completionTime(end, end + 60000L))
	}

	@Test
	fun normalizeTrimsAndRejectsBlank() {
		assertEquals("Buy milk", normalizeTaskText("  Buy milk \n"))
		assertNull(normalizeTaskText("   "))
		assertNull(normalizeTaskText(""))
		assertNull(normalizeTaskText(null))
	}

	@Test
	fun normalizeTaskTextLimitsLength() {
		val long = "a".repeat(MAX_TASK_TEXT_LENGTH + 10)
		assertEquals(MAX_TASK_TEXT_LENGTH, normalizeTaskText(long)?.length)
		val emoji = "a".repeat(MAX_TASK_TEXT_LENGTH - 1) + "\uD83D\uDE00"
		assertEquals("a".repeat(MAX_TASK_TEXT_LENGTH - 1), normalizeTaskText(emoji))
		val space = "a".repeat(MAX_TASK_TEXT_LENGTH - 1) + " b"
		assertEquals("a".repeat(MAX_TASK_TEXT_LENGTH - 1), normalizeTaskText(space))
	}
}
