package de.markusfisch.android.shadetasks.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.activity.EditTaskActivity
import de.markusfisch.android.shadetasks.activity.MainActivity
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.Entry
import de.markusfisch.android.shadetasks.receiver.ActionReceiver
import de.markusfisch.android.shadetasks.receiver.scheduleTaskRefresh

const val MAX_VISIBLE_TASKS = 5
const val KEY_TASK_TEXT = "task_text"

private const val CHANNEL_TASKS = "tasks"
private const val NOTIFICATION_ID = 1

private const val REQUEST_OPEN = 1
private const val REQUEST_ADD = 2
private const val REQUEST_RESTORE = 3
private const val REQUEST_DONE = 4
private const val REQUEST_EDIT = 5
private const val COMPLETION_FEEDBACK_MS = 300L

private val recentlyCompleted = mutableListOf<Entry>()
private val notificationHandler = Handler(Looper.getMainLooper())

internal fun Context.showTaskCompletion(entry: Entry, onFinished: () -> Unit) {
	val completed = entry.copy(done = System.currentTimeMillis())
	val context = applicationContext
	recentlyCompleted.add(completed)
	notificationHandler.postDelayed({
		recentlyCompleted.remove(completed)
		try {
			context.postTaskNotification()
		} finally {
			onFinished()
		}
	}, COMPLETION_FEEDBACK_MS)
	// The native checkbox toggles in System UI. Leave it in place
	// during the animation and only redraw the icon on older devices.
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
		context.postTaskNotification()
	}
}

fun Context.postTaskNotification() {
	scheduleTaskRefresh()
	val nm = getSystemService(NotificationManager::class.java)
	if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
		createChannel(nm)
	}
	try {
		nm.notify(NOTIFICATION_ID, buildTaskNotification())
	} catch (_: SecurityException) {
		// POST_NOTIFICATIONS wasn't granted.
	}
}

fun Context.areTaskNotificationsEnabled(): Boolean {
	val nm = getSystemService(NotificationManager::class.java)
	if (!nm.areNotificationsEnabled()) {
		return false
	}
	if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
		val channel = nm.getNotificationChannel(CHANNEL_TASKS)
		if (channel?.importance == NotificationManager.IMPORTANCE_NONE) {
			return false
		}
	}
	return true
}

private fun Context.buildTaskNotification(): Notification {
	val openEntries = db.getOpenEntries()
	val openCount = openEntries.size
	val feedback = recentlyCompleted.filter { completed ->
		openEntries.none {
			it.taskId == completed.taskId
		}
	}
	val entries = (openEntries + feedback)
		.sortedByDescending { it.taskId }
		.take(MAX_VISIBLE_TASKS)

	val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
		Notification.Builder(this, CHANNEL_TASKS)
	} else {
		@Suppress("DEPRECATION")
		Notification.Builder(this).setPriority(Notification.PRIORITY_LOW)
	}
	builder.setSmallIcon(R.drawable.ic_notify)
		.setOngoing(true)
		.setOnlyAlertOnce(true)
		.setShowWhen(false)
		.setVisibility(Notification.VISIBILITY_SECRET)
		.setContentTitle(
			if (openCount > 0) {
				resources.getQuantityString(
					R.plurals.open_tasks,
					openCount,
					openCount
				)
			} else {
				getString(R.string.nothing_to_do)
			}
		)
		.setContentIntent(
			PendingIntent.getActivity(
				this,
				REQUEST_OPEN,
				// Match the launcher intent so an existing task is brought
				// to front instead of stacking another MainActivity.
				Intent.makeMainActivity(
					ComponentName(this, MainActivity::class.java)
				).addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
				PendingIntent.FLAG_IMMUTABLE or
						PendingIntent.FLAG_UPDATE_CURRENT
			)
		)
		.setDeleteIntent(
			actionPendingIntent(
				ActionReceiver.ACTION_RESTORE,
				REQUEST_RESTORE
			)
		)
		.addAction(buildAddAction())
		.setStyle(Notification.DecoratedCustomViewStyle())
		.setCustomBigContentView(buildTaskList(entries, openCount))
	if (openEntries.isNotEmpty()) {
		builder.setContentText(openEntries.joinToString(", ") { it.text })
	}
	return builder.build()
}

private fun Context.buildAddAction(): Notification.Action {
	val remoteInput = RemoteInput.Builder(KEY_TASK_TEXT)
		.setLabel(getString(R.string.new_task))
		.build()
	// RemoteInput requires a mutable PendingIntent.
	val flags = PendingIntent.FLAG_UPDATE_CURRENT or
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				PendingIntent.FLAG_MUTABLE
			} else 0
	val pendingIntent = PendingIntent.getBroadcast(
		this,
		REQUEST_ADD,
		Intent(this, ActionReceiver::class.java)
			.setAction(ActionReceiver.ACTION_ADD),
		flags
	)
	return Notification.Action.Builder(
		Icon.createWithResource(this, R.drawable.ic_add),
		getString(R.string.add),
		pendingIntent
	).addRemoteInput(remoteInput).build()
}

private fun Context.buildTaskList(
	entries: List<Entry>,
	openCount: Int
): RemoteViews {
	val views = RemoteViews(packageName, R.layout.notification_tasks)
	views.removeAllViews(R.id.tasks)
	entries.forEach { entry ->
		val row = RemoteViews(packageName, R.layout.notification_task)
		row.setTextViewText(R.id.text, entry.text)
		if (entry.done == null) {
			row.setOnClickPendingIntent(
				R.id.check,
				actionPendingIntent(
					ActionReceiver.ACTION_DONE,
					REQUEST_DONE,
					entry
				)
			)
		} else {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				row.setCompoundButtonChecked(R.id.check, true)
				row.setBoolean(R.id.check, "setEnabled", false)
			} else {
				row.setImageViewResource(
					R.id.check,
					R.drawable.ic_check_box_checked
				)
			}
			row.setContentDescription(
				R.id.check,
				getString(R.string.task_completed)
			)
		}
		row.setOnClickPendingIntent(
			R.id.text,
			PendingIntent.getActivity(
				this,
				REQUEST_EDIT,
				Intent(this, EditTaskActivity::class.java)
					.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
					.setData(
						Uri.fromParts("today-task", entry.taskId.toString(), null)
					)
					.putExtra(EditTaskActivity.EXTRA_TASK_ID, entry.taskId),
				PendingIntent.FLAG_IMMUTABLE or
						PendingIntent.FLAG_UPDATE_CURRENT
			)
		)
		views.addView(R.id.tasks, row)
	}
	views.setViewVisibility(
		R.id.empty,
		if (entries.isEmpty()) View.VISIBLE else View.GONE
	)
	val more = openCount - entries.count { it.done == null }
	if (more > 0) {
		views.setTextViewText(
			R.id.more,
			resources.getQuantityString(R.plurals.more, more, more)
		)
		views.setViewVisibility(R.id.more, View.VISIBLE)
	} else {
		views.setViewVisibility(R.id.more, View.GONE)
	}
	return views
}

private fun Context.actionPendingIntent(
	action: String,
	requestCode: Int,
	entry: Entry? = null
): PendingIntent {
	val intent = Intent(this, ActionReceiver::class.java).setAction(action)
	if (entry != null) {
		intent.data = Uri.fromParts(
			"today-entry", "${entry.taskId}/${entry.due}", null
		)
		intent.putExtra(ActionReceiver.EXTRA_TASK_ID, entry.taskId)
		intent.putExtra(ActionReceiver.EXTRA_DUE, entry.due)
	}
	return PendingIntent.getBroadcast(
		this,
		requestCode,
		intent,
		PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
	)
}

// Creating an existing channel again only updates its name, so this
// also translates the name after the system language changed.
private fun Context.createChannel(nm: NotificationManager) {
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
		return
	}
	val channel = NotificationChannel(
		CHANNEL_TASKS,
		getString(R.string.channel_tasks),
		NotificationManager.IMPORTANCE_LOW
	)
	channel.lockscreenVisibility = Notification.VISIBILITY_SECRET
	channel.setSound(null, null)
	channel.setShowBadge(false)
	channel.enableLights(false)
	channel.enableVibration(false)
	nm.createNotificationChannel(channel)
}
