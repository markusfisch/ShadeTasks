package de.markusfisch.android.today.widget

import android.content.Context
import android.graphics.Typeface
import android.text.format.DateFormat
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import de.markusfisch.android.today.R
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

// A simple month grid: one row of weekday names and six rows of days.
class MonthView(context: Context, attrs: AttributeSet?) :
	LinearLayout(context, attrs) {
	var onDaySelected: ((day: Int) -> Unit)? = null

	private val dayViews = ArrayList<TextView>(42)
	private val dayHeight = resources.getDimensionPixelSize(R.dimen.day_height)
	private var year = 0
	private var month = 0
	private var firstCell = 0
	private var daysInMonth = 0
	private var today = 0
	private var selectedDay = 0
	private var markedDays: Set<Int> = emptySet()

	init {
		orientation = VERTICAL
		addWeekdayRow()
		repeat(6) { addWeekRow() }
	}

	fun setMonth(year: Int, month: Int, selectedDay: Int) {
		this.year = year
		this.month = month
		val cal = Calendar.getInstance()
		val now = cal.clone() as Calendar
		cal.clear()
		cal.set(year, month, 1)
		firstCell = (cal.get(Calendar.DAY_OF_WEEK) - cal.firstDayOfWeek + 7) % 7
		daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
		today = if (now.get(Calendar.YEAR) == year &&
			now.get(Calendar.MONTH) == month
		) now.get(Calendar.DAY_OF_MONTH) else 0
		this.selectedDay = selectedDay
		markedDays = emptySet()
		update()
	}

	fun setMarkedDays(days: Set<Int>) {
		markedDays = days
		update()
	}

	private fun update() {
		val cal = Calendar.getInstance()
		val datePattern = DateFormat.getBestDateTimePattern(
			Locale.getDefault(),
			"EEEEdMMMMyyyy"
		)
		for ((index, view) in dayViews.withIndex()) {
			val day = index - firstCell + 1
			if (day < 1 || day > daysInMonth) {
				view.text = ""
				view.visibility = if (index >= 35 &&
					firstCell + daysInMonth <= 35
				) GONE else INVISIBLE
				continue
			}
			view.visibility = VISIBLE
			view.text = String.format(Locale.getDefault(), "%d", day)
			view.setTypeface(
				null,
				if (day == today) Typeface.BOLD else Typeface.NORMAL
			)
			view.isSelected = day == selectedDay
			val marked = day in markedDays
			view.setCompoundDrawablesWithIntrinsicBounds(
				0, 0, 0,
				if (marked) R.drawable.ic_dot else R.drawable.ic_no_dot
			)
			// The number alone doesn't say which date it is or that the
			// dot marks completed tasks.
			cal.clear()
			cal.set(year, month, day)
			val date = DateFormat.format(datePattern, cal)
			view.contentDescription = if (marked) {
				context.getString(R.string.day_with_completions, date)
			} else date
		}
	}

	private fun addWeekdayRow() {
		val row = newRow()
		val names = DateFormatSymbols.getInstance().shortWeekdays
		val first = Calendar.getInstance().firstDayOfWeek
		for (i in 0 until 7) {
			val weekday = (first - 1 + i) % 7 + 1
			row.addView(newCell().apply {
				text = names[weekday]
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
		val day = dayViews.indexOf(view) - firstCell + 1
		if (day in 1..daysInMonth) {
			selectedDay = day
			update()
			onDaySelected?.invoke(day)
		}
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
