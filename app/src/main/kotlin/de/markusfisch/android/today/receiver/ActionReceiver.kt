package de.markusfisch.android.today.receiver

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.markusfisch.android.today.app.db
import de.markusfisch.android.today.database.normalizeTaskText
import de.markusfisch.android.today.notification.KEY_TASK_TEXT
import de.markusfisch.android.today.notification.postTaskNotification

class ActionReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent?) {
		val changed = when (intent?.action) {
			ACTION_DONE -> {
				val id = intent.getLongExtra(EXTRA_TASK_ID, 0L)
				id > 0L && db.markDone(id)
			}

			ACTION_ADD -> {
				val text = RemoteInput.getResultsFromIntent(intent)
					?.getCharSequence(KEY_TASK_TEXT)
				normalizeTaskText(text)?.let { db.insertTask(it) > 0L } ?: false
			}

			ACTION_RESTORE -> false
			else -> return
		}
		// Always re-post: this updates the list, clears the inline
		// reply spinner and restores a dismissed notification.
		context.postTaskNotification()
		if (changed) {
			taskChangeListeners.toList().forEach { it() }
		}
	}

	companion object {
		internal val taskChangeListeners = mutableSetOf<() -> Unit>()

		const val ACTION_DONE = "de.markusfisch.android.today.DONE"
		const val ACTION_ADD = "de.markusfisch.android.today.ADD"
		const val ACTION_RESTORE = "de.markusfisch.android.today.RESTORE"
		const val EXTRA_TASK_ID = "task_id"
	}
}
