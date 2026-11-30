package de.markusfisch.android.today.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class TimeTest {
	private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) =
		Calendar.getInstance().run {
			clear()
			set(y, m, d, h, min)
			timeInMillis
		}

	@Test
	fun dayStartIsLocalMidnight() {
		assertEquals(
			at(2026, Calendar.NOVEMBER, 29),
			dayStart(at(2026, Calendar.NOVEMBER, 29, 23, 59))
		)
		assertEquals(
			at(2026, Calendar.NOVEMBER, 30),
			dayStart(at(2026, Calendar.NOVEMBER, 30, 0, 1))
		)
	}

	@Test
	fun dayStartAddsDays() {
		assertEquals(
			at(2027, Calendar.JANUARY, 1),
			dayStart(at(2026, Calendar.DECEMBER, 31, 12), 1)
		)
	}

	@Test
	fun monthStartWrapsYear() {
		assertEquals(
			at(2027, Calendar.JANUARY, 1),
			monthStart(2026, Calendar.DECEMBER, 1)
		)
	}

	@Test
	fun normalizeTrimsAndRejectsBlank() {
		assertEquals("Buy milk", normalizeTaskText("  Buy milk \n"))
		assertNull(normalizeTaskText("   "))
		assertNull(normalizeTaskText(""))
		assertNull(normalizeTaskText(null))
	}
}
