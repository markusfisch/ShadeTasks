package de.markusfisch.android.shadetasks.receiver

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.widget.Toast
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.Recurrence
import de.markusfisch.android.shadetasks.database.localDate
import de.markusfisch.android.shadetasks.database.normalizeTaskText
import de.markusfisch.android.shadetasks.notification.KEY_TASK_TEXT
import de.markusfisch.android.shadetasks.notification.postTaskNotification
import de.markusfisch.android.shadetasks.notification.showTaskCompletion

class ActionReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent?) {
		val changed = when (intent?.action) {
			ACTION_DONE -> {
				val id = intent.getLongExtra(EXTRA_TASK_ID, 0L)
				val intervalStart = intent.getLongExtra(
					EXTRA_INTERVAL_START,
					Long.MIN_VALUE
				).takeUnless { it == Long.MIN_VALUE }
				val task = if (id > 0L) db.getTask(id) else null
				val now = System.currentTimeMillis()
				val intervalDays = intent.getIntExtra(EXTRA_INTERVAL_DAYS, -1)
				if (task != null) {
					if (task.recurrence.days != intervalDays ||
						task.intervalStart(localDate(now)) != intervalStart
					) {
						Toast.makeText(
							context,
							R.string.task_list_updated,
							Toast.LENGTH_SHORT
						).show()
					} else if (
						markDone(context, id, task.recurrence, intervalStart, now)
					) {
						val pending = goAsync()
						context.showTaskCompletion(
							task.copy(intervalStart = intervalStart)
						) {
							pending.finish()
						}
						dispatchTaskChange()
						return
					}
				}
				false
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

	private fun markDone(
		context: Context,
		id: Long,
		recurrence: Recurrence,
		intervalStart: Long?,
		now: Long
	): Boolean = try {
		db.markDone(id, recurrence, intervalStart, now)
	} catch (_: SQLiteException) {
		Toast.makeText(
			context,
			R.string.task_save_failed,
			Toast.LENGTH_SHORT
		).show()
		false
	}

	companion object {
		internal val taskChangeListeners = mutableSetOf<() -> Unit>()

		internal fun dispatchTaskChange() {
			taskChangeListeners.toList().forEach { it() }
		}

		const val ACTION_DONE = "de.markusfisch.android.shadetasks.DONE"
		const val ACTION_ADD = "de.markusfisch.android.shadetasks.ADD"
		const val ACTION_RESTORE = "de.markusfisch.android.shadetasks.RESTORE"
		const val EXTRA_TASK_ID = "task_id"
		const val EXTRA_INTERVAL_START = "interval_start"
		const val EXTRA_INTERVAL_DAYS = "interval_days"
	}
}
