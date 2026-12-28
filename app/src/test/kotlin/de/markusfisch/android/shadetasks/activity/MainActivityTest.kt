package de.markusfisch.android.shadetasks.activity

import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.ListView
import android.widget.TextView
import de.markusfisch.android.shadetasks.CALL_BACK
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.STRETCH
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.Database
import de.markusfisch.android.shadetasks.database.Recurrence
import de.markusfisch.android.shadetasks.database.localDate
import de.markusfisch.android.shadetasks.receiver.ActionReceiver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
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
	fun missedTaskCanBeCheckedAndUncheckedOnAPastDay() {
		val created = Calendar.getInstance().apply { add(Calendar.DATE, -9) }
		val past = Calendar.getInstance().apply { add(Calendar.DATE, -4) }
		val selected = listOf(
			past.get(Calendar.YEAR),
			past.get(Calendar.MONTH),
			past.get(Calendar.DAY_OF_MONTH)
		)

		val id = db.insertTask(STRETCH, localDate(created.timeInMillis))
		taskId = id
		val saved = Bundle().apply {
			putInt(MainActivity.STATE_YEAR, selected[0])
			putInt(MainActivity.STATE_MONTH, selected[1])
			putInt(MainActivity.STATE_DAY, selected[2])
			putLong(MainActivity.STATE_LAST_TODAY, localDate(System.currentTimeMillis()))
		}
		Robolectric.buildActivity(MainActivity::class.java).setup(saved).use {
			val list = it.get().findViewById<ListView>(R.id.task_list)
			for (checked in listOf(false, true, false)) {
				assertEquals(id, list.adapter.getItemId(list.count - 1))
				val row = list.adapter.getView(list.count - 1, null, list)
				val checkBox = row.findViewById<CheckBox>(R.id.done)
				assertEquals(checked, checkBox.isChecked)
				assertEquals(
					if (checked) View.VISIBLE else View.GONE,
					row.findViewById<TextView>(R.id.time).visibility
				)
				checkBox.performClick()
			}
			it.get().findViewById<View>(R.id.add_task).performClick()
			assertEquals(
				localDate(past.timeInMillis),
				shadowOf(it.get()).nextStartedActivity
					.getLongExtra(EditTaskActivity.EXTRA_START, 0L)
			)
			val state = Bundle()
			it.saveInstanceState(state)
			assertEquals(selected, selection(state))
			assertEquals(
				listOf(localDate(past.timeInMillis)),
				db.getDoneDates(0L, Long.MAX_VALUE)
			)
		}
	}

	@Test
	fun failedCompletionExplainsTheRefreshedList() {
		val id = db.insertTask(CALL_BACK)
		taskId = id
		Robolectric.buildActivity(MainActivity::class.java).setup().use {
			val list = it.get().findViewById<ListView>(R.id.task_list)
			val position = (0 until list.count).first { position ->
				list.adapter.getItemId(position) == id
			}
			val row = list.adapter.getView(position, null, list)
			// Complete the task elsewhere, so the shown row is stale.
			val entry = db.getOpenEntries().single { entry -> entry.taskId == id }
			db.check(entry.taskId, entry.due)

			row.findViewById<CheckBox>(R.id.done).performClick()

			assertEquals(
				it.get().getString(R.string.task_list_updated),
				ShadowToast.getTextOfLatestToast()
			)
		}
	}

	@Test
	fun rejectedCompletionShowsErrorInAppAndNotification() {
		val id = db.insertTask(CALL_BACK)
		taskId = id
		Robolectric.buildActivity(MainActivity::class.java).setup().use {
			val activity = it.get()
			SQLiteDatabase.openDatabase(
				activity.getDatabasePath(Database.FILE_NAME).path,
				null,
				SQLiteDatabase.OPEN_READWRITE
			).use { database ->
				database.execSQL(
					"""CREATE TRIGGER reject_insert BEFORE INSERT ON ${Database.COMPLETIONS}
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
					val entry = db.getOpenEntries().single()
					val intent = Intent(activity, ActionReceiver::class.java)
						.setAction(ActionReceiver.ACTION_DONE)
						.putExtra(ActionReceiver.EXTRA_TASK_ID, entry.taskId)
						.putExtra(ActionReceiver.EXTRA_DUE, entry.due)
					ActionReceiver().onReceive(activity, intent)
					assertEquals(
						activity.getString(R.string.task_save_failed),
						ShadowToast.getTextOfLatestToast()
					)
					assertEquals(id, db.getOpenEntries().single().taskId)
					assertEquals(0, db.getDoneDates(0L, Long.MAX_VALUE).size)
				} finally {
					database.execSQL("DROP TRIGGER reject_insert")
				}
			}
		}
	}

	private fun today() = Calendar.getInstance().run {
		listOf(get(Calendar.YEAR), get(Calendar.MONTH), get(Calendar.DAY_OF_MONTH))
	}

	private fun selection(state: Bundle) = listOf(
		state.getInt(MainActivity.STATE_YEAR),
		state.getInt(MainActivity.STATE_MONTH),
		state.getInt(MainActivity.STATE_DAY)
	)
}
