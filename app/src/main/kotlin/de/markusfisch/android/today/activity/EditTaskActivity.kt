package de.markusfisch.android.today.activity

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import de.markusfisch.android.today.R
import de.markusfisch.android.today.app.db
import de.markusfisch.android.today.database.normalizeTaskText
import de.markusfisch.android.today.notification.postTaskNotification

class EditTaskActivity : Activity() {
	private var taskId = 0L

	override fun onCreate(state: Bundle?) {
		super.onCreate(state)

		taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
		val task = db.getTask(taskId)
		if (task == null) {
			finish()
			return
		}

		setContentView(R.layout.activity_edit_task)
		val textView = findViewById<EditText>(R.id.text)
		val saveButton = findViewById<Button>(R.id.save)

		if (state == null) {
			textView.setText(task.text)
			textView.setSelection(textView.text.length)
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
		findViewById<Button>(R.id.remove).setOnClickListener {
			db.removeTask(taskId)
			postTaskNotification()
			finish()
		}
	}

	private fun save(text: CharSequence?) {
		val normalized = normalizeTaskText(text) ?: return
		db.updateTaskText(taskId, normalized)
		postTaskNotification()
		finish()
	}

	companion object {
		const val EXTRA_TASK_ID = "task_id"
	}
}
