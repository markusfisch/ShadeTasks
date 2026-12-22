package de.markusfisch.android.shadetasks.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.util.Calendar
import java.util.TimeZone

class TimeTest {
	@Test
	fun monthStartDoesNotCarryForwardADaylightSavingGap() {
		val originalZone = TimeZone.getDefault()
		TimeZone.setDefault(TimeZone.getTimeZone("America/Asuncion"))
		try {
			val midnight = Instant.parse("2017-11-01T03:00:00Z").toEpochMilli()
			assertEquals(midnight, monthStart(2017, Calendar.NOVEMBER))
			assertEquals(midnight, dayStart(localDate(2017, Calendar.NOVEMBER, 1)))
		} finally {
			TimeZone.setDefault(originalZone)
		}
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
		val letter = "a"
		val filler = letter.repeat(MAX_TASK_TEXT_LENGTH - 1)
		val long = letter.repeat(MAX_TASK_TEXT_LENGTH + 10)
		assertEquals(MAX_TASK_TEXT_LENGTH, normalizeTaskText(long)?.length)
		val emoji = filler + "\uD83D\uDE00"
		assertEquals(filler, normalizeTaskText(emoji))
		val space = filler + " b"
		assertEquals(filler, normalizeTaskText(space))
	}
}
