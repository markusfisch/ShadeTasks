package de.markusfisch.android.shadetasks.activity

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.Entry
import de.markusfisch.android.shadetasks.database.dayStart
import de.markusfisch.android.shadetasks.notification.areTaskNotificationsEnabled
import de.markusfisch.android.shadetasks.notification.notifyTaskChange
import de.markusfisch.android.shadetasks.notification.postTaskNotification
import de.markusfisch.android.shadetasks.notification.taskChangeListeners
import de.markusfisch.android.shadetasks.widget.MonthView
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale

class MainActivity : Activity() {
	private val adapter = TaskAdapter()
	private val onTasksChanged: () -> Unit = { updateCalendar() }

	private lateinit var notificationsBanner: View
	private lateinit var monthTitle: TextView
	private lateinit var monthView: MonthView

	private var selectedDate = LocalDate.now()
	private var lastToday = selectedDate

	override fun onCreate(state: Bundle?) {
		super.onCreate(state)
		setContentView(R.layout.activity_main)

		notificationsBanner = findViewById(R.id.notifications_banner)
		val listView = findViewById<ListView>(R.id.task_list)
		val calendarPane = findViewById<ScrollView>(R.id.calendar_pane)
		val calendar = layoutInflater.inflate(
			R.layout.calendar_panel, calendarPane, false
		)
		if (resources.configuration.screenWidthDp >= TWO_PANE_MIN_WIDTH_DP) {
			calendarPane.addView(calendar)
			calendarPane.visibility = View.VISIBLE
		} else {
			listView.addHeaderView(calendar, null, false)
		}
		monthTitle = calendar.findViewById(R.id.month_title)
		monthView = calendar.findViewById(R.id.month)

		findViewById<View>(R.id.notification_settings).setOnClickListener {
			openNotificationSettings()
		}
		findViewById<View>(R.id.add_task).setOnClickListener {
			startActivity(
				Intent(this, EditTaskActivity::class.java)
					.putExtra(EditTaskActivity.EXTRA_START, selectedDate.toEpochDay())
			)
		}
		calendar.findViewById<View>(R.id.previous_month).setOnClickListener {
			changeMonth(-1)
		}
		calendar.findViewById<View>(R.id.next_month).setOnClickListener {
			changeMonth(1)
		}
		monthView.onDaySelected = { selected ->
			selectedDate = selected
			updateTaskList()
		}
		listView.adapter = adapter
		listView.setOnItemClickListener { _, _, _, id ->
			startActivity(
				Intent(this, EditTaskActivity::class.java)
					.putExtra(EditTaskActivity.EXTRA_TASK_ID, id)
			)
		}

		if (state == null) {
			requestNotificationPermissionOnce()
		} else {
			selectedDate = LocalDate.ofEpochDay(state.getLong(STATE_SELECTED_DATE))
			// Remember which date was today when the state was saved, so
			// updateCalendar() can still follow to the new date.
			lastToday = LocalDate.ofEpochDay(state.getLong(STATE_LAST_TODAY))
		}
	}

	override fun onStart() {
		super.onStart()
		taskChangeListeners.add(onTasksChanged)
	}

	override fun onResume() {
		super.onResume()
		postTaskNotification()
		notificationsBanner.visibility = if (
			areTaskNotificationsEnabled()
		) View.GONE else View.VISIBLE
		updateCalendar()
	}

	override fun onStop() {
		taskChangeListeners.remove(onTasksChanged)
		super.onStop()
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putLong(STATE_SELECTED_DATE, selectedDate.toEpochDay())
		outState.putLong(STATE_LAST_TODAY, lastToday.toEpochDay())
	}

	private fun changeMonth(delta: Long) {
		selectedDate = selectedDate.plusMonths(delta)
		updateCalendar()
	}

	private fun updateCalendar() {
		val today = LocalDate.now()
		if (selectedDate == lastToday) selectedDate = today
		lastToday = today
		val firstDay = selectedDate.withDayOfMonth(1)
		monthTitle.text = DateFormat.format(
			DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMMyyyy"),
			dayStart(firstDay)
		)
		monthView.setMonth(
			selectedDate,
			db.getDoneDates(firstDay, firstDay.plusMonths(1))
		)
		updateTaskList()
	}

	private fun updateTaskList() {
		adapter.setEntries(db.getEntries(selectedDate))
	}

	// A task is done on the day it's checked on in the calendar.
	private fun selectedDayNow(): Long =
		ZonedDateTime.now().with(selectedDate).toInstant().toEpochMilli()

	private fun setDone(entry: Entry, done: Boolean) {
		val changed = try {
			if (done) {
				db.check(entry.taskId, entry.due, selectedDayNow())
			} else {
				db.uncheck(entry.taskId, entry.due)
			}
		} catch (_: SQLiteException) {
			null
		}
		// The refreshed list resets the checkbox, so say why.
		val message = when (changed) {
			null -> R.string.task_save_failed
			// The entry changed elsewhere, for example in the notification.
			false -> R.string.task_list_updated
			true -> null
		}
		message?.let {
			Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
		}
		notifyTaskChange()
	}

	private fun requestNotificationPermissionOnce() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
			return
		}
		val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
		if (prefs.getBoolean(PREF_ASKED, false) ||
			checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
			PackageManager.PERMISSION_GRANTED
		) {
			return
		}
		prefs.edit().putBoolean(PREF_ASKED, true).apply()
		requestPermissions(
			arrayOf(Manifest.permission.POST_NOTIFICATIONS),
			REQUEST_NOTIFICATIONS
		)
	}

	private fun openNotificationSettings() {
		startActivity(
			Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
				.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
		)
	}

	private fun formatDone(done: Long): String =
		DateUtils.formatDateTime(this, done, DateUtils.FORMAT_SHOW_TIME)

	private inner class TaskAdapter : BaseAdapter() {
		private var entries: List<Entry> = emptyList()

		fun setEntries(entries: List<Entry>) {
			this.entries = entries
			notifyDataSetChanged()
		}

		override fun getCount() = entries.size.coerceAtLeast(1)
		override fun getItem(position: Int) = entries.getOrNull(position)
		override fun getItemId(position: Int) = getItem(position)?.taskId ?: -1L
		override fun areAllItemsEnabled() = false
		override fun isEnabled(position: Int) = position in entries.indices
		override fun getViewTypeCount() = 2
		override fun getItemViewType(position: Int) =
			if (isEnabled(position)) 0 else 1

		override fun getView(
			position: Int,
			convertView: View?,
			parent: ViewGroup
		): View {
			val entry = getItem(position) ?: return convertView ?: layoutInflater.inflate(
				R.layout.item_no_tasks,
				parent,
				false
			)
			val view = convertView ?: layoutInflater.inflate(
				R.layout.item_task,
				parent,
				false
			)
			val checkbox = view.findViewById<CheckBox>(R.id.done)
			checkbox.setOnCheckedChangeListener(null)
			checkbox.isChecked = entry.done != null
			val planned = entry.done == null &&
					entry.due > LocalDate.now()
			checkbox.isEnabled = !planned
			checkbox.contentDescription = entry.text
			checkbox.setOnCheckedChangeListener { _, checked ->
				setDone(entry, checked)
			}
			val timeView = view.findViewById<TextView>(R.id.time)
			val status = if (planned) {
				getString(R.string.planned)
			} else {
				entry.done?.let { formatDone(it) }
			}
			timeView.text = status
			timeView.visibility = if (status == null) {
				View.GONE
			} else {
				View.VISIBLE
			}
			view.findViewById<TextView>(R.id.text).text = entry.text
			return view
		}
	}

	companion object {
		internal const val STATE_SELECTED_DATE = "selected_date"
		internal const val STATE_LAST_TODAY = "last_today_date"

		private const val TWO_PANE_MIN_WIDTH_DP = 640
		private const val PREFS = "prefs"
		private const val PREF_ASKED = "asked_for_notifications"
		private const val REQUEST_NOTIFICATIONS = 1
	}
}
