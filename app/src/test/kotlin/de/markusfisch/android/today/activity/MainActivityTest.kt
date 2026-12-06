package de.markusfisch.android.today.activity

import android.os.Bundle
import android.os.SystemClock
import android.widget.CheckBox
import android.widget.ListView
import de.markusfisch.android.today.R
import de.markusfisch.android.today.app.db
import de.markusfisch.android.today.database.Recurrence
import de.markusfisch.android.today.database.localDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityTest {
	private var taskId = 0L

	@After
	fun tearDown() {
		if (taskId > 0L) db.removeTask(taskId)
	}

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

	@Test
	fun reopeningCompletionKeepsTheSelectedDay() {
		val due = Calendar.getInstance().apply {
			clear()
			set(2026, Calendar.DECEMBER, 7, 12, 0)
		}
		val completed = (due.clone() as Calendar).apply { add(Calendar.DATE, 1) }
		val now = (due.clone() as Calendar).apply { add(Calendar.DATE, 2) }
		SystemClock.setCurrentTimeMillis(now.timeInMillis)

		val id = db.insertTask("Stretch", due.timeInMillis, Recurrence.WEEKLY)
		taskId = id
		db.markDone(id, Recurrence.WEEKLY, localDate(due.timeInMillis), completed.timeInMillis)
		val saved = Bundle().apply {
			putInt("year", 2026)
			putInt("month", Calendar.DECEMBER)
			putInt("day", 8)
			putLong("last_today_date", localDate(now.timeInMillis))
		}
		Robolectric.buildActivity(MainActivity::class.java).setup(saved).use {
			val list = it.get().findViewById<ListView>(R.id.task_list)
			val completedRow = list.adapter.getView(list.count - 1, null, list)
			completedRow.findViewById<CheckBox>(R.id.done).performClick()

			val reopened = Bundle()
			it.saveInstanceState(reopened)
			assertEquals(listOf(2026, Calendar.DECEMBER, 8), selection(reopened))
			assertEquals(id, list.adapter.getItemId(list.count - 1))
			val openRow = list.adapter.getView(list.count - 1, null, list)
			assertEquals(false, openRow.findViewById<CheckBox>(R.id.done).isChecked)
		}
	}

	@Test
	fun failedCompletionExplainsTheRefreshedList() {
		val id = db.insertTask("Call back")
		taskId = id
		Robolectric.buildActivity(MainActivity::class.java).setup().use {
			val list = it.get().findViewById<ListView>(R.id.task_list)
			val position = (0 until list.count).first { position ->
				list.adapter.getItemId(position) == id
			}
			val row = list.adapter.getView(position, null, list)
			// Complete the task elsewhere, so the shown row is stale.
			db.markDone(id, Recurrence.NONE, null)

			row.findViewById<CheckBox>(R.id.done).performClick()

			assertEquals(
				it.get().getString(R.string.task_list_updated),
				ShadowToast.getTextOfLatestToast()
			)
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
