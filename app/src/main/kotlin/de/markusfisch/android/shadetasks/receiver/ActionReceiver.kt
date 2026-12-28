package de.markusfisch.android.shadetasks.receiver

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.normalizeTaskText
import de.markusfisch.android.shadetasks.notification.KEY_TASK_TEXT
import de.markusfisch.android.shadetasks.notification.notifyTaskChange
import java.time.LocalDate

internal const val COMPLETION_FEEDBACK_MS = 300L

class ActionReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent?) {
		when (intent?.action) {
			ACTION_DONE -> {
				val taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
				val due = LocalDate.ofEpochDay(
					intent.getLongExtra(EXTRA_DUE, 0L)
				)
				if (check(context, taskId, due)) {
					// System UI toggles the checkbox. Let it be seen
					// before the entry disappears.
					val pending = goAsync()
					Handler(Looper.getMainLooper()).postDelayed({
						try {
							context.notifyTaskChange()
						} finally {
							pending.finish()
						}
					}, COMPLETION_FEEDBACK_MS)
					return
				}
			}

			ACTION_ADD -> {
				val text = RemoteInput.getResultsFromIntent(intent)
					?.getCharSequence(KEY_TASK_TEXT)
				val normalized = normalizeTaskText(text)
				if (normalized != null) {
					val saved = try {
						db.insertTask(normalized) > 0L
					} catch (_: SQLiteException) {
						false
					}
					if (!saved) {
						Toast.makeText(
							context,
							R.string.task_save_failed,
							Toast.LENGTH_SHORT
						).show()
					}
				}
			}

			ACTION_RESTORE -> Unit
			else -> return
		}
		// Always re-post: this updates the list, clears the inline
		// reply spinner and restores a dismissed notification.
		context.notifyTaskChange()
	}

	private fun check(context: Context, taskId: Long, due: LocalDate): Boolean {
		val message = try {
			if (db.check(taskId, due)) return true
			R.string.task_list_updated
		} catch (_: SQLiteException) {
			R.string.task_save_failed
		}
		Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
		return false
	}

	companion object {
		const val ACTION_DONE = "de.markusfisch.android.shadetasks.DONE"
		const val ACTION_ADD = "de.markusfisch.android.shadetasks.ADD"
		const val ACTION_RESTORE = "de.markusfisch.android.shadetasks.RESTORE"
		const val EXTRA_TASK_ID = "entry_task_id"

		// The due date as an epoch day.
		const val EXTRA_DUE = "entry_due"
	}
}
