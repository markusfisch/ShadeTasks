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
	fun normalizeTrimsAndRejectsBlank() {
		assertEquals("Buy milk", normalizeTaskText("  Buy milk \n"))
		assertNull(normalizeTaskText("   "))
		assertNull(normalizeTaskText(""))
		assertNull(normalizeTaskText(null))
	}
}
