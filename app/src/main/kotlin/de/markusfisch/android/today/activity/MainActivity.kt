package de.markusfisch.android.today.activity

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.markusfisch.android.today.R
import de.markusfisch.android.today.app.db
import de.markusfisch.android.today.database.Task
import de.markusfisch.android.today.database.dayOfMonth
import de.markusfisch.android.today.database.monthStart
import de.markusfisch.android.today.notification.areTaskNotificationsEnabled
import de.markusfisch.android.today.notification.postTaskNotification
import de.markusfisch.android.today.receiver.ActionReceiver
import de.markusfisch.android.today.widget.MonthView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
	private val adapter = TaskAdapter()
	private val onNotificationTasksChanged: () -> Unit = { updateCalendar() }

	private lateinit var notificationsBanner: View
	private lateinit var monthTitle: TextView
	private lateinit var monthView: MonthView

	private var year = 0
	private var month = 0
	private var day = 0
	private var lastToday = Calendar.getInstance()

	override fun onCreate(state: Bundle?) {
		super.onCreate(state)
		setContentView(R.layout.activity_main)

		notificationsBanner = findViewById(R.id.notifications_banner)
		val listView = findViewById<ListView>(R.id.task_list)
		val calendarPane = findViewById<ScrollView>(R.id.calendar_pane)
		val calendar = layoutInflater.inflate(R.layout.calendar_panel, calendarPane, false)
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
		calendar.findViewById<View>(R.id.previous_month).setOnClickListener {
			changeMonth(-1)
		}
		calendar.findViewById<View>(R.id.next_month).setOnClickListener {
			changeMonth(1)
		}
		monthView.onDaySelected = { selected ->
			day = selected
			updateTaskList()
		}
		listView.adapter = adapter
		listView.setOnItemClickListener { _, _, _, id ->
			startActivity(Intent(this, EditTaskActivity::class.java)
				.putExtra(EditTaskActivity.EXTRA_TASK_ID, id))
		}

		val now = Calendar.getInstance()
		year = state?.getInt(STATE_YEAR) ?: now.get(Calendar.YEAR)
		month = state?.getInt(STATE_MONTH) ?: now.get(Calendar.MONTH)
		day = state?.getInt(STATE_DAY) ?: now.get(Calendar.DAY_OF_MONTH)
		// Remember which day was today when the state was saved, so
		// updateCalendar() can still follow to the new date.
		state?.getLong(STATE_LAST_TODAY, 0L)?.takeIf { it > 0L }?.let {
			lastToday.timeInMillis = it
		}

		if (state == null) {
			requestNotificationPermissionOnce()
		}
	}

	override fun onStart() {
		super.onStart()
		ActionReceiver.taskChangeListeners.add(onNotificationTasksChanged)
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
		ActionReceiver.taskChangeListeners.remove(onNotificationTasksChanged)
		super.onStop()
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putInt(STATE_YEAR, year)
		outState.putInt(STATE_MONTH, month)
		outState.putInt(STATE_DAY, day)
		outState.putLong(STATE_LAST_TODAY, lastToday.timeInMillis)
	}

	override fun onCreateOptionsMenu(menu: Menu): Boolean {
		menuInflater.inflate(R.menu.activity_main, menu)
		return true
	}

	override fun onOptionsItemSelected(item: MenuItem): Boolean =
		when (item.itemId) {
			R.id.add_task -> {
				startActivity(Intent(this, EditTaskActivity::class.java))
				true
			}

			R.id.export_tasks -> {
				startExport()
				true
			}

			R.id.import_tasks -> {
				startImport()
				true
			}

			else -> super.onOptionsItemSelected(item)
		}

	@Deprecated("Deprecated in Java")
	override fun onActivityResult(
		requestCode: Int,
		resultCode: Int,
		data: Intent?
	) {
		super.onActivityResult(requestCode, resultCode, data)
		val uri = data?.data
		if (resultCode != RESULT_OK || uri == null) {
			return
		}
		when (requestCode) {
			REQUEST_EXPORT -> export(uri)
			REQUEST_IMPORT -> askToImport(uri)
		}
	}

	private fun changeMonth(delta: Int) {
		val cal = Calendar.getInstance()
		cal.clear()
		cal.set(year, month, 1)
		cal.add(Calendar.MONTH, delta)
		year = cal.get(Calendar.YEAR)
		month = cal.get(Calendar.MONTH)
		day = day.coerceAtMost(cal.getActualMaximum(Calendar.DAY_OF_MONTH))
		updateCalendar()
	}

	private fun updateCalendar() {
		val today = Calendar.getInstance()
		if (year == lastToday.get(Calendar.YEAR) &&
			month == lastToday.get(Calendar.MONTH) &&
			day == lastToday.get(Calendar.DAY_OF_MONTH)
		) {
			year = today.get(Calendar.YEAR)
			month = today.get(Calendar.MONTH)
			day = today.get(Calendar.DAY_OF_MONTH)
		}
		lastToday = today
		val from = monthStart(year, month)
		monthTitle.text = DateFormat.format(
			DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMMyyyy"),
			from
		)
		monthView.setMonth(year, month, day)
		monthView.setMarkedDays(
			db.getDoneTimestamps(from, monthStart(year, month, 1))
				.map { dayOfMonth(it) }
				.toSet()
		)
		updateTaskList()
	}

	private fun updateTaskList() {
		val cal = Calendar.getInstance()
		cal.clear()
		cal.set(year, month, day)
		val from = cal.timeInMillis
		cal.add(Calendar.DAY_OF_MONTH, 1)
		adapter.setTasks(db.getTasksForDay(from, cal.timeInMillis))
	}

	private fun setTaskDone(task: Task, done: Boolean) {
		if (done) {
			db.markDone(task.id, task.dueDate)
		} else {
			db.reopen(task.id, task.dueDate)
		}
		postTaskNotification()
		updateCalendar()
	}

	private fun startExport() {
		val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
		startActivityForResult(
			Intent(Intent.ACTION_CREATE_DOCUMENT)
				.addCategory(Intent.CATEGORY_OPENABLE)
				.setType("application/octet-stream")
				.putExtra(Intent.EXTRA_TITLE, "today-$date.db"),
			REQUEST_EXPORT
		)
	}

	private fun export(uri: Uri) {
		val resolver = contentResolver
		runInBackground({
			resolver.openOutputStream(uri)?.use {
				db.exportTo(it)
				true
			} ?: false
		}) { success ->
			toast(if (success) R.string.export_success else R.string.export_failed)
		}
	}

	private fun startImport() {
		startActivityForResult(
			Intent(Intent.ACTION_OPEN_DOCUMENT)
				.addCategory(Intent.CATEGORY_OPENABLE)
				.setType("*/*"),
			REQUEST_IMPORT
		)
	}

	private fun askToImport(uri: Uri) {
		AlertDialog.Builder(this)
			.setTitle(R.string.import_tasks)
			.setMessage(R.string.import_replaces_all)
			.setPositiveButton(android.R.string.ok) { _, _ ->
				import(uri)
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun import(uri: Uri) {
		val resolver = contentResolver
		runInBackground({
			resolver.openInputStream(uri)?.use {
				db.importFrom(it)
			} ?: false
		}) { success ->
			toast(if (success) R.string.import_success else R.string.import_failed)
			if (success) {
				applicationContext.postTaskNotification()
				// Reaches whichever activity instance is visible now.
				ActionReceiver.dispatchTaskChange()
			}
		}
	}

	// Content providers may need to download or upload the file first,
	// which must not block the UI thread. The activity may be recreated
	// meanwhile, so the result only uses the application context.
	private fun runInBackground(
		work: () -> Boolean,
		onResult: (Boolean) -> Unit
	) {
		val handler = Handler(Looper.getMainLooper())
		Thread {
			val success = try {
				work()
			} catch (_: Exception) {
				false
			}
			handler.post { onResult(success) }
		}.start()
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
		val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
				.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
		} else {
			Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
				.setData(Uri.fromParts("package", packageName, null))
		}
		startActivity(intent)
	}

	private fun toast(message: Int) {
		Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
	}

	private inner class TaskAdapter : BaseAdapter() {
		private var tasks: List<Task> = emptyList()

		fun setTasks(tasks: List<Task>) {
			this.tasks = tasks
			notifyDataSetChanged()
		}

		override fun getCount() = tasks.size.coerceAtLeast(1)
		override fun getItem(position: Int) = tasks.getOrNull(position)
		override fun getItemId(position: Int) = getItem(position)?.id ?: -1L
		override fun areAllItemsEnabled() = false
		override fun isEnabled(position: Int) = position in tasks.indices
		override fun getViewTypeCount() = 2
		override fun getItemViewType(position: Int) =
			if (isEnabled(position)) 0 else 1

		override fun getView(
			position: Int,
			convertView: View?,
			parent: ViewGroup
		): View {
			val task = getItem(position) ?: return convertView ?: layoutInflater.inflate(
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
			checkbox.isChecked = task.done != null
			checkbox.isEnabled = !task.planned
			checkbox.contentDescription = task.text
			checkbox.setOnCheckedChangeListener { _, checked ->
				setTaskDone(task, checked)
			}
			val timeView = view.findViewById<TextView>(R.id.time)
			val status = if (task.planned) getString(R.string.planned) else task.done?.let {
				DateFormat.getTimeFormat(this@MainActivity)
					.format(Date(it))
			}
			timeView.text = status
			timeView.visibility = if (status == null) View.GONE else View.VISIBLE
			view.findViewById<TextView>(R.id.text).text = task.text
			return view
		}
	}

	private companion object {
		const val TWO_PANE_MIN_WIDTH_DP = 640
		const val STATE_YEAR = "year"
		const val STATE_MONTH = "month"
		const val STATE_DAY = "day"
		const val STATE_LAST_TODAY = "last_today"
		const val PREFS = "prefs"
		const val PREF_ASKED = "asked_for_notifications"
		const val REQUEST_NOTIFICATIONS = 1
		const val REQUEST_EXPORT = 2
		const val REQUEST_IMPORT = 3
	}
}
