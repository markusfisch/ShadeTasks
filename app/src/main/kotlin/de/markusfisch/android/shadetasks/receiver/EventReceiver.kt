package de.markusfisch.android.shadetasks.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.markusfisch.android.shadetasks.notification.postTaskNotification
import java.util.Calendar

private const val ACTION_REFRESH = "de.markusfisch.android.shadetasks.REFRESH"

internal const val REFRESH_WINDOW_MS = 10 * 60 * 1000L

fun Context.scheduleTaskRefresh() {
	val midnight = Calendar.getInstance().apply {
		add(Calendar.DAY_OF_MONTH, 1)
		set(Calendar.HOUR_OF_DAY, 0)
		set(Calendar.MINUTE, 0)
		set(Calendar.SECOND, 0)
		set(Calendar.MILLISECOND, 0)
	}
	val refresh = PendingIntent.getBroadcast(
		this,
		0,
		Intent(this, EventReceiver::class.java).setAction(ACTION_REFRESH),
		PendingIntent.FLAG_IMMUTABLE
	)
	// The notification can wait while the device is in Doze. Turning on
	// the screen exits Doze and lets Android deliver an overdue refresh.
	getSystemService(AlarmManager::class.java)
		.setWindow(
			AlarmManager.RTC_WAKEUP,
			midnight.timeInMillis,
			REFRESH_WINDOW_MS,
			refresh
		)
}

class EventReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent?) {
		when (intent?.action) {
			Intent.ACTION_BOOT_COMPLETED,
			Intent.ACTION_MY_PACKAGE_REPLACED,
			Intent.ACTION_TIME_CHANGED,
			Intent.ACTION_TIMEZONE_CHANGED,
			Intent.ACTION_LOCALE_CHANGED,
			ACTION_REFRESH -> {
				context.postTaskNotification()
				ActionReceiver.dispatchTaskChange()
			}
		}
	}
}
