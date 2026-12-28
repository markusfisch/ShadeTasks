package de.markusfisch.android.shadetasks.widget

import android.content.Context
import android.graphics.Typeface
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import de.markusfisch.android.shadetasks.R
import de.markusfisch.android.shadetasks.database.dayStart
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

// A simple month grid: one row of weekday names and six rows of days.
class MonthView(context: Context, attrs: AttributeSet?) :
	LinearLayout(context, attrs) {
	var onDaySelected: ((date: LocalDate) -> Unit)? = null

	private val dayViews = ArrayList<TextView>(42)
	private val dayHeight = resources.getDimensionPixelSize(R.dimen.day_height)
	private val firstDayOfWeek =
		WeekFields.of(Locale.getDefault()).firstDayOfWeek
	private var selectedDate = LocalDate.now()
	private var markedDates: Set<LocalDate> = emptySet()

	init {
		orientation = VERTICAL
		addWeekdayRow()
		repeat(6) { addWeekRow() }
	}

	// Shows the month of the selected date.
	fun setMonth(selectedDate: LocalDate, markedDates: Set<LocalDate>) {
		this.selectedDate = selectedDate
		this.markedDates = markedDates
		update()
	}

	private fun update() {
		val today = LocalDate.now()
		val month = selectedDate.month
		val firstCell = selectedDate.withDayOfMonth(1)
			.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
		val lastRow = dayViews.size - 7
		val lastRowIsEmpty = firstCell.plusDays(lastRow.toLong()).month != month
		val datePattern = DateFormat.getBestDateTimePattern(
			Locale.getDefault(),
			"EEEEdMMMMyyyy"
		)
		for ((index, view) in dayViews.withIndex()) {
			val date = firstCell.plusDays(index.toLong())
			view.tag = date
			if (date.month != month) {
				view.text = null
				view.visibility = if (index >= lastRow && lastRowIsEmpty) {
					GONE
				} else INVISIBLE
				continue
			}
			view.visibility = VISIBLE
			view.text = String.format(Locale.getDefault(), "%d", date.dayOfMonth)
			view.setTypeface(
				null,
				if (date == today) Typeface.BOLD else Typeface.NORMAL
			)
			view.isSelected = date == selectedDate
			val marked = date in markedDates
			view.setCompoundDrawablesWithIntrinsicBounds(
				0, 0, 0,
				if (marked) R.drawable.ic_dot else R.drawable.ic_no_dot
			)
			// The number alone doesn't say which date it is or that the
			// dot marks completed tasks.
			val description = DateFormat.format(datePattern, dayStart(date))
			view.contentDescription = if (marked) {
				context.getString(R.string.day_with_completions, description)
			} else description
		}
	}

	private fun addWeekdayRow() {
		val row = newRow()
		for (i in 0L until 7L) {
			row.addView(newCell().apply {
				text = firstDayOfWeek.plus(i)
					.getDisplayName(TextStyle.SHORT, Locale.getDefault())
				alpha = 0.6f
				setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
			})
		}
		addView(row)
	}

	private fun addWeekRow() {
		val row = newRow()
		for (i in 0 until 7) {
			val cell = newCell().apply {
				setBackgroundResource(R.drawable.bg_day)
				setOnClickListener(::onDayClick)
			}
			dayViews.add(cell)
			row.addView(cell)
		}
		addView(row)
	}

	private fun onDayClick(view: View) {
		val date = view.tag as LocalDate
		selectedDate = date
		update()
		onDaySelected?.invoke(date)
	}

	private fun newRow() = LinearLayout(context).apply {
		orientation = HORIZONTAL
		layoutParams = LayoutParams(
			LayoutParams.MATCH_PARENT,
			LayoutParams.WRAP_CONTENT
		)
	}

	private fun newCell() = TextView(context).apply {
		gravity = Gravity.CENTER
		minHeight = dayHeight
		layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
	}
}
