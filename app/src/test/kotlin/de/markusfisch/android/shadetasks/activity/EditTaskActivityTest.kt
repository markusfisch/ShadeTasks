package de.markusfisch.android.shadetasks.activity

import android.app.AlertDialog
import android.app.RemoteInput
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import de.markusfisch.android.shadetasks.ORIGINAL
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.DAY
import de.markusfisch.android.shadetasks.database.Database
import de.markusfisch.android.shadetasks.database.Recurrence
import de.markusfisch.android.shadetasks.database.localDate
import de.markusfisch.android.shadetasks.notification.KEY_TASK_TEXT
import de.markusfisch.android.shadetasks.receiver.ActionReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditTaskActivityTest {
	@Test
	fun savingDeletedTaskKeepsDraftAndShowsError() {
		val id = db.insertTask(ORIGINAL)
		val intent = Intent(RuntimeEnvironment.getApplication(), EditTaskActivity::class.java)
			.putExtra(EditTaskActivity.EXTRA_TASK_ID, id)
		Robolectric.buildActivity(EditTaskActivity::class.java, intent).setup().use {
			db.removeTask(id)
			assertFailedSaveKeepsDraft(it.get())
		}
	}

	@Test
	fun newTaskStartsOnTheGivenDay() {
		val start = localDate(System.currentTimeMillis()) + 3 * DAY
		val intent = Intent(RuntimeEnvironment.getApplication(), EditTaskActivity::class.java)
			.putExtra(EditTaskActivity.EXTRA_START, start)
		Robolectric.buildActivity(EditTaskActivity::class.java, intent).setup().use {
			val activity = it.get()
			assertNotEquals(activity.getString(R.string.new_task), activity.title)
			activity.findViewById<EditText>(R.id.text).setText(ORIGINAL)
			activity.findViewById<Button>(R.id.save).performClick()

			assertTrue(activity.isFinishing)
			assertTrue(db.getOpenEntries().isEmpty())
			val entry = db.getEntries(start).single()
			assertEquals(ORIGINAL, entry.text)
			db.removeTask(entry.taskId)
		}
	}

	@Test
	fun recurrenceLabelsMatchEnumOrder() {
		val labels = RuntimeEnvironment.getApplication().resources
			.getStringArray(R.array.recurrences).toList()
		assertEquals(
			Recurrence.entries.map {
				when (it) {
					Recurrence.NONE -> "Does not repeat"
					Recurrence.DAILY -> "Daily"
					Recurrence.WEEKLY -> "Weekly"
					Recurrence.EVERY_30_DAYS -> "Every 30 days"
				}
			},
			labels
		)
	}

	@Test
	fun removeConfirmationSurvivesRecreation() {
		val id = db.insertTask(ORIGINAL)
		val intent = Intent(RuntimeEnvironment.getApplication(), EditTaskActivity::class.java)
			.putExtra(EditTaskActivity.EXTRA_TASK_ID, id)
		Robolectric.buildActivity(EditTaskActivity::class.java, intent).setup().use {
			it.get().findViewById<Button>(R.id.remove).performClick()
			val before = ShadowAlertDialog.getLatestAlertDialog()
			assertTrue(before.isShowing)

			it.recreate()

			val after = ShadowAlertDialog.getLatestAlertDialog()
			assertFalse(before.isShowing)
			assertNotSame(before, after)
			assertTrue(after.isShowing)
		}
	}

	@Test
	fun repeatingTaskCanBeEndedInsteadOfRemoved() {
		val id = db.insertTask(
			ORIGINAL,
			localDate(System.currentTimeMillis()) - 2 * DAY,
			Recurrence.DAILY
		)
		val intent = Intent(RuntimeEnvironment.getApplication(), EditTaskActivity::class.java)
			.putExtra(EditTaskActivity.EXTRA_TASK_ID, id)
		Robolectric.buildActivity(EditTaskActivity::class.java, intent).setup().use {
			val activity = it.get()
			activity.findViewById<Button>(R.id.remove).performClick()
			ShadowAlertDialog.getLatestAlertDialog()
				.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
			shadowOf(Looper.getMainLooper()).idle()

			assertTrue(activity.isFinishing)
			assertEquals(Recurrence.NONE, db.getTask(id)?.recurrence)
			assertTrue(db.getOpenEntries().none { entry -> entry.taskId == id })
		}
	}

	@Test
	fun oneTimeTaskCanOnlyBeRemoved() {
		val id = db.insertTask(ORIGINAL)
		val intent = Intent(RuntimeEnvironment.getApplication(), EditTaskActivity::class.java)
			.putExtra(EditTaskActivity.EXTRA_TASK_ID, id)
		Robolectric.buildActivity(EditTaskActivity::class.java, intent).setup().use {
			it.get().findViewById<Button>(R.id.remove).performClick()
			assertEquals(
				View.GONE,
				ShadowAlertDialog.getLatestAlertDialog()
					.getButton(AlertDialog.BUTTON_NEUTRAL).visibility
			)
		}
	}

	@Test
	fun rejectedRemovalKeepsEditorOpenAndShowsError() {
		val id = db.insertTask(ORIGINAL)
		val intent = Intent(RuntimeEnvironment.getApplication(), EditTaskActivity::class.java)
			.putExtra(EditTaskActivity.EXTRA_TASK_ID, id)
		Robolectric.buildActivity(EditTaskActivity::class.java, intent).setup().use {
			val activity = it.get()
			SQLiteDatabase.openDatabase(
				activity.getDatabasePath(Database.FILE_NAME).path,
				null,
				SQLiteDatabase.OPEN_READWRITE
			).use { database ->
				database.execSQL(
					"""CREATE TRIGGER reject_delete BEFORE DELETE ON ${Database.TASKS}
						BEGIN SELECT RAISE(ABORT, 'rejected'); END"""
				)
				try {
					activity.findViewById<Button>(R.id.remove).performClick()
					ShadowAlertDialog.getLatestAlertDialog()
						.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
					// The dialog dispatches button clicks through a handler.
					shadowOf(Looper.getMainLooper()).idle()

					assertFalse(activity.isFinishing)
					val error = activity.findViewById<TextView>(R.id.save_error)
					assertEquals(View.VISIBLE, error.visibility)
					assertEquals(
						activity.getString(R.string.task_remove_failed),
						error.text.toString()
					)
					assertEquals(ORIGINAL, db.getTask(id)?.text)
				} finally {
					database.execSQL("DROP TRIGGER reject_delete")
				}
			}
		}
	}

	@Test
	fun rejectedInsertShowsErrorInEditorAndInlineReply() {
		Robolectric.buildActivity(EditTaskActivity::class.java).setup().use {
			val activity = it.get()
			SQLiteDatabase.openDatabase(
				activity.getDatabasePath(Database.FILE_NAME).path,
				null,
				SQLiteDatabase.OPEN_READWRITE
			).use { database ->
				database.execSQL(
					"""CREATE TRIGGER reject_insert BEFORE INSERT ON ${Database.TASKS}
						BEGIN SELECT RAISE(IGNORE); END"""
				)
				try {
					assertFailedSaveKeepsDraft(activity)
					assertFailedInlineReplyShowsError()
				} finally {
					database.execSQL("DROP TRIGGER reject_insert")
				}
			}
		}
	}

	private fun assertFailedInlineReplyShowsError() {
		val context = RuntimeEnvironment.getApplication()
		val intent = Intent(context, ActionReceiver::class.java)
			.setAction(ActionReceiver.ACTION_ADD)
		RemoteInput.addResultsToIntent(
			arrayOf(RemoteInput.Builder(KEY_TASK_TEXT).build()),
			intent,
			Bundle().apply { putCharSequence(KEY_TASK_TEXT, "Unsaved task") }
		)
		val openEntries = db.getOpenEntries()

		ActionReceiver().onReceive(context, intent)

		assertEquals(context.getString(R.string.task_save_failed), ShadowToast.getTextOfLatestToast())
		assertEquals(openEntries, db.getOpenEntries())
	}

	private fun assertFailedSaveKeepsDraft(activity: EditTaskActivity) {
		val draft = "Unsaved draft"
		val text = activity.findViewById<EditText>(R.id.text)
		text.setText(draft)
		activity.findViewById<Button>(R.id.save).performClick()

		assertFalse(activity.isFinishing)
		assertEquals(draft, text.text.toString())
		assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.save_error).visibility)
	}
}
