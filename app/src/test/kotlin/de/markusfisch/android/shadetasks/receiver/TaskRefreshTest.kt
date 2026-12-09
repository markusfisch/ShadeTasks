package de.markusfisch.android.shadetasks.receiver

import android.app.AlarmManager
import android.content.Intent
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.Recurrence
import de.markusfisch.android.shadetasks.database.localDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TaskRefreshTest {
	@Test
	fun staleCompletionRefreshesNotificationWithoutCompletingEitherOccurrence() {
		val context = RuntimeEnvironment.getApplication()
		val now = System.currentTimeMillis()
		val yesterday = Calendar.getInstance().apply {
			timeInMillis = now
			add(Calendar.DATE, -1)
		}.timeInMillis
		val id = db.insertTask("Stretch", yesterday, Recurrence.DAILY)
		val intent = Intent(context, ActionReceiver::class.java)
			.setAction(ActionReceiver.ACTION_DONE)
			.putExtra(ActionReceiver.EXTRA_TASK_ID, id)
			.putExtra(ActionReceiver.EXTRA_INTERVAL_START, localDate(yesterday))
			.putExtra(ActionReceiver.EXTRA_INTERVAL_DAYS, 1)

		ActionReceiver().onReceive(context, intent)

		assertEquals(context.getString(R.string.task_list_updated), ShadowToast.getTextOfLatestToast())
		assertTrue(db.getDoneTimestamps(yesterday, now + 1).isEmpty())
		assertEquals(localDate(now), db.getOpenTasks(now).single { it.id == id }.intervalStart)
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
}
