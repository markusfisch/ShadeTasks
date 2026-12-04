package de.markusfisch.android.today.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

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
}
