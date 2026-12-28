package de.markusfisch.android.shadetasks.activity

import android.app.Activity
import android.app.AlertDialog
import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.app.db
import de.markusfisch.android.shadetasks.database.MAX_TASK_TEXT_LENGTH
import de.markusfisch.android.shadetasks.database.Recurrence
import de.markusfisch.android.shadetasks.database.dayStart
import de.markusfisch.android.shadetasks.database.localDate
import de.markusfisch.android.shadetasks.database.normalizeTaskText
import de.markusfisch.android.shadetasks.notification.notifyTaskChange

class EditTaskActivity : Activity() {
	private var taskId = 0L
	private var start = 0L
	private var initialRecurrence = Recurrence.NONE
	private lateinit var repeat: Spinner
	private var removeDialog: AlertDialog? = null

	override fun onCreate(state: Bundle?) {
		super.onCreate(state)

		taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
		val today = localDate(System.currentTimeMillis())
		start = intent.getLongExtra(EXTRA_START, today)
		val task = db.getTask(taskId)
		if (state == null && taskId != 0L && task == null) {
			finish()
			return
		}

		setContentView(R.layout.activity_edit_task)
		if (taskId == 0L) {
			title = if (start == today) {
				getString(R.string.new_task)
			} else {
				getString(R.string.starting_on, formatDate(start))
			}
		}
		val textView = findViewById<EditText>(R.id.text)
		textView.filters = arrayOf(
			InputFilter.LengthFilter(MAX_TASK_TEXT_LENGTH)
		)
		val saveButton = findViewById<Button>(R.id.save)
		repeat = findViewById(R.id.recurrence)
		repeat.adapter = ArrayAdapter.createFromResource(
			this, R.array.recurrences, android.R.layout.simple_spinner_item
		).apply {
			setDropDownViewResource(
				android.R.layout.simple_spinner_dropdown_item
			)
		}

		initialRecurrence = Recurrence.entries[
			state?.getInt(STATE_INITIAL_RECURRENCE) ?: (
					task?.recurrence ?: Recurrence.NONE
					).ordinal
		]
		if (state == null) {
			textView.setText(task?.text)
			textView.setSelection(textView.text.length)
			repeat.setSelection(initialRecurrence.ordinal)
		}

		saveButton.isEnabled = normalizeTaskText(textView.text) != null
		textView.addTextChangedListener(object : TextWatcher {
			override fun beforeTextChanged(
				s: CharSequence?, start: Int, count: Int, after: Int
			) = Unit

			override fun onTextChanged(
				s: CharSequence?, start: Int, before: Int, count: Int
			) = Unit

			override fun afterTextChanged(s: Editable?) {
				saveButton.isEnabled = normalizeTaskText(s) != null
			}
		})
		textView.setOnEditorActionListener { _, actionId, _ ->
			if (actionId == EditorInfo.IME_ACTION_DONE) {
				save(textView.text)
				true
			} else false
		}
		saveButton.setOnClickListener { save(textView.text) }
		findViewById<Button>(R.id.cancel).setOnClickListener { finish() }
		findViewById<Button>(R.id.remove).apply {
			visibility = if (task == null) View.GONE else View.VISIBLE
			setOnClickListener { askToRemove() }
		}
		if (task != null &&
			state?.getBoolean(STATE_ASKING_TO_REMOVE) == true
		) {
			askToRemove()
		}
	}

	override fun onDestroy() {
		// Dismiss the dialog so it doesn't leak its window when the
		// activity is recreated. It's shown again from the saved state.
		removeDialog?.dismiss()
		super.onDestroy()
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putInt(STATE_INITIAL_RECURRENCE, initialRecurrence.ordinal)
		outState.putBoolean(
			STATE_ASKING_TO_REMOVE,
			removeDialog?.isShowing == true
		)
	}

	// Removing a task also deletes its history, so confirm first. Offer to
	// end a repeating task instead, which keeps the history.
	private fun askToRemove() {
		removeDialog = AlertDialog.Builder(this)
			.setPositiveButton(R.string.remove) { _, _ -> remove() }
			.setNegativeButton(android.R.string.cancel, null)
			.apply {
				if (initialRecurrence == Recurrence.NONE) {
					setMessage(R.string.remove_task_confirm)
				} else {
					setMessage(R.string.remove_or_end_task_confirm)
					setNeutralButton(R.string.end_task) { _, _ -> end() }
				}
			}
			.show()
	}

	private fun end() {
		val ended = try {
			db.endTask(taskId)
		} catch (_: SQLiteException) {
			false
		}
		if (!ended) {
			showError(R.string.task_save_failed)
			return
		}
		notifyTaskChange()
		finish()
	}

	private fun remove() {
		try {
			db.removeTask(taskId)
		} catch (_: SQLiteException) {
			showError(R.string.task_remove_failed)
			return
		}
		notifyTaskChange()
		finish()
	}

	private fun save(text: CharSequence?) {
		val normalized = normalizeTaskText(text) ?: return
		val recurrence = Recurrence.entries[repeat.selectedItemPosition]
		val saved = try {
			if (taskId == 0L) {
				db.insertTask(normalized, start, recurrence) > 0L
			} else {
				db.updateTask(
					taskId,
					normalized,
					recurrence.takeIf { it != initialRecurrence }
				)
			}
		} catch (_: SQLiteException) {
			false
		}
		if (!saved) {
			showError(R.string.task_save_failed)
			return
		}
		notifyTaskChange()
		finish()
	}

	private fun formatDate(date: Long): String = DateUtils.formatDateTime(
		this,
		dayStart(date),
		DateUtils.FORMAT_SHOW_DATE or
				DateUtils.FORMAT_SHOW_WEEKDAY or
				DateUtils.FORMAT_ABBREV_ALL
	)

	private fun showError(message: Int) {
		findViewById<TextView>(R.id.save_error).apply {
			setText(message)
			visibility = View.VISIBLE
		}
	}

	companion object {
		const val EXTRA_TASK_ID = "task_id"

		// The date a new task starts on as a date key (see localDate()).
		const val EXTRA_START = "start"

		private const val STATE_INITIAL_RECURRENCE = "initial_recurrence"
		private const val STATE_ASKING_TO_REMOVE = "asking_to_remove"
	}
}
