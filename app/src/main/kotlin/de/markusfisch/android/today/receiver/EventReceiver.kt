package de.markusfisch.android.today.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.markusfisch.android.today.notification.postTaskNotification

class EventReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent?) {
		when (intent?.action) {
			Intent.ACTION_BOOT_COMPLETED,
			Intent.ACTION_MY_PACKAGE_REPLACED ->
				context.postTaskNotification()
		}
	}
}
