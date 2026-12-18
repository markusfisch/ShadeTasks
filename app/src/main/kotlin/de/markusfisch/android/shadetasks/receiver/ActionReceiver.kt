package de.markusfisch.android.shadetasks.receiver

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.widget.Toast
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.normalizeTaskText
import de.markusfisch.android.shadetasks.notification.KEY_TASK_TEXT
import de.markusfisch.android.shadetasks.notification.postTaskNotification
import de.markusfisch.android.shadetasks.notification.showTaskCompletion

class ActionReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent?) {
		val changed = when (intent?.action) {
			ACTION_DONE -> {
				val taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
				val due = intent.getLongExtra(EXTRA_DUE, 0L)
				// An old notification can show an entry that isn't listed
				// anymore. It's checked all the same.
				val entry = db.getOpenEntries().find {
					it.taskId == taskId && it.due == due
				}
				val checked = check(context, taskId, due)
				if (checked && entry != null) {
					val pending = goAsync()
					context.showTaskCompletion(entry) { pending.finish() }
					dispatchTaskChange()
					return
				}
				checked
			}

			ACTION_ADD -> {
				val text = RemoteInput.getResultsFromIntent(intent)
					?.getCharSequence(KEY_TASK_TEXT)
				val normalized = normalizeTaskText(text)
				if (normalized == null) {
					false
				} else {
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
					saved
				}
			}

			ACTION_RESTORE -> false
			else -> return
		}
		// Always re-post: this updates the list, clears the inline
		// reply spinner and restores a dismissed notification.
		context.postTaskNotification()
		if (changed) {
			dispatchTaskChange()
		}
	}

	private fun check(context: Context, taskId: Long, due: Long): Boolean {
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
		internal val taskChangeListeners = mutableSetOf<() -> Unit>()

		internal fun dispatchTaskChange() {
			taskChangeListeners.toList().forEach { it() }
		}

		const val ACTION_DONE = "de.markusfisch.android.shadetasks.DONE"
		const val ACTION_ADD = "de.markusfisch.android.shadetasks.ADD"
		const val ACTION_RESTORE = "de.markusfisch.android.shadetasks.RESTORE"
		const val EXTRA_TASK_ID = "entry_task_id"
		const val EXTRA_DUE = "entry_due"
	}
}
