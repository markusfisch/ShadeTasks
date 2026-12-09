package de.markusfisch.android.shadetasks.activity

import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.os.SystemClock
import android.widget.CheckBox
import android.widget.ListView
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.Database
import de.markusfisch.android.shadetasks.database.Recurrence
import de.markusfisch.android.shadetasks.database.localDate
import de.markusfisch.android.shadetasks.receiver.ActionReceiver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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

	@Test
	fun rejectedCompletionShowsErrorInAppAndNotification() {
		val id = db.insertTask("Call back")
		taskId = id
		Robolectric.buildActivity(MainActivity::class.java).setup().use {
			val activity = it.get()
			SQLiteDatabase.openDatabase(
				activity.getDatabasePath(Database.FILE_NAME).path,
				null,
				SQLiteDatabase.OPEN_READWRITE
			).use { database ->
				database.execSQL(
					"""CREATE TRIGGER reject_update BEFORE UPDATE ON ${Database.TASKS}
						BEGIN SELECT RAISE(ABORT, 'rejected'); END"""
				)
				try {
					val list = activity.findViewById<ListView>(R.id.task_list)
					val position = (0 until list.count).first { position ->
						list.adapter.getItemId(position) == id
					}
					list.adapter.getView(position, null, list)
						.findViewById<CheckBox>(R.id.done).performClick()
					assertEquals(
						activity.getString(R.string.task_save_failed),
						ShadowToast.getTextOfLatestToast()
					)

					ShadowToast.reset()
					val intent = Intent(activity, ActionReceiver::class.java)
						.setAction(ActionReceiver.ACTION_DONE)
						.putExtra(ActionReceiver.EXTRA_TASK_ID, id)
						.putExtra(ActionReceiver.EXTRA_INTERVAL_DAYS, 0)
					ActionReceiver().onReceive(activity, intent)
					assertEquals(
						activity.getString(R.string.task_save_failed),
						ShadowToast.getTextOfLatestToast()
					)
					assertNull(db.getTask(id)?.done)
				} finally {
					database.execSQL("DROP TRIGGER reject_update")
				}
			}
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
