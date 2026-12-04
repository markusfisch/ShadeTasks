package de.markusfisch.android.today.activity

import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityTest {
	@Test
	fun restoredSelectionFollowsTodayAcrossTimeZones() {
		val originalTimeZone = TimeZone.getDefault()
		try {
			TimeZone.setDefault(TimeZone.getTimeZone("GMT+14:00"))
			val saved = Bundle()
			Robolectric.buildActivity(MainActivity::class.java).setup().use {
				it.saveInstanceState(saved)
				assertEquals(today(), selection(saved))
			}

			TimeZone.setDefault(TimeZone.getTimeZone("GMT-12:00"))
			assertNotEquals(selection(saved), today())
			val restored = Bundle()
			Robolectric.buildActivity(MainActivity::class.java).setup(saved).use {
				it.saveInstanceState(restored)
				assertEquals(today(), selection(restored))
			}
		} finally {
			TimeZone.setDefault(originalTimeZone)
		}
	}

	private fun today() = Calendar.getInstance().run {
		listOf(get(Calendar.YEAR), get(Calendar.MONTH), get(Calendar.DAY_OF_MONTH))
	}

	private fun selection(state: Bundle) = listOf(
		state.getInt("year"),
		state.getInt("month"),
		state.getInt("day")
	)
}
