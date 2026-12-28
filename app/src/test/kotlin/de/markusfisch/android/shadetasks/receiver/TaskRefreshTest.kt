package de.markusfisch.android.shadetasks.receiver

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.STRETCH
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.Recurrence
import de.markusfisch.android.shadetasks.database.localDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.util.Calendar
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TaskRefreshTest {
	@Test
	fun staleCheckOnlyRefreshesTheNotification() {
		val context = RuntimeEnvironment.getApplication()
		val now = System.currentTimeMillis()
		val yesterday = Calendar.getInstance().apply {
			timeInMillis = now
			add(Calendar.DATE, -1)
		}.timeInMillis
		val id = db.insertTask(STRETCH, localDate(yesterday), Recurrence.DAILY)
		// Checked in the app, but the notification still shows it.
		val stale = db.getOpenEntries(yesterday).single { it.taskId == id }
		db.check(stale.taskId, stale.due, yesterday)
		val intent = Intent(context, ActionReceiver::class.java)
			.setAction(ActionReceiver.ACTION_DONE)
			.putExtra(ActionReceiver.EXTRA_TASK_ID, stale.taskId)
			.putExtra(ActionReceiver.EXTRA_DUE, stale.due)

		ActionReceiver().onReceive(context, intent)

		assertEquals(context.getString(R.string.task_list_updated), ShadowToast.getTextOfLatestToast())
		assertEquals(
			yesterday,
			db.getEntries(localDate(yesterday), now).single { it.taskId == id }.done
		)
		assertEquals(localDate(now), db.getOpenEntries(now).single { it.taskId == id }.due)
		val alarmManager = context.getSystemService(AlarmManager::class.java)
		val alarm = shadowOf(alarmManager).peekNextScheduledAlarm()
		assertEquals(AlarmManager.RTC_WAKEUP, alarm?.getType())
		assertEquals(REFRESH_WINDOW_MS, alarm?.getWindowLengthMs())
		val midnight = Calendar.getInstance().apply {
			timeInMillis = now
			add(Calendar.DATE, 1)
			set(Calendar.HOUR_OF_DAY, 0)
			set(Calendar.MINUTE, 0)
			set(Calendar.SECOND, 0)
			set(Calendar.MILLISECOND, 0)
		}.timeInMillis
		assertEquals(midnight, alarm?.getTriggerAtMs())
	}

	@Test
	fun oldNotificationChecksTheEntryItShows() {
		val context = RuntimeEnvironment.getApplication()
		val yesterday = Calendar.getInstance().apply {
			add(Calendar.DATE, -1)
		}.timeInMillis
		val id = db.insertTask(STRETCH, localDate(yesterday), Recurrence.DAILY)
		val shown = db.getOpenEntries(yesterday).single { it.taskId == id }

		// goAsync() works for delivered broadcasts only.
		context.sendBroadcast(
			Intent(context, ActionReceiver::class.java)
				.setAction(ActionReceiver.ACTION_DONE)
				.putExtra(ActionReceiver.EXTRA_TASK_ID, shown.taskId)
				.putExtra(ActionReceiver.EXTRA_DUE, shown.due)
		)
		val notifications = shadowOf(
			context.getSystemService(NotificationManager::class.java)
		)
		val looper = shadowOf(Looper.getMainLooper())
		looper.idle()
		assertEquals(0, notifications.size())
		looper.idleFor(COMPLETION_FEEDBACK_MS, TimeUnit.MILLISECONDS)
		assertEquals(1, notifications.size())

		assertNotNull(
			db.getEntries(localDate(System.currentTimeMillis()))
				.single { it.taskId == id && it.due == shown.due }.done
		)
		assertEquals(
			localDate(System.currentTimeMillis()),
			db.getOpenEntries().single { it.taskId == id }.due
		)
	}
}
