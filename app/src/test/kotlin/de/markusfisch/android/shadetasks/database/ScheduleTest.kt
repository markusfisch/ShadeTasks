package de.markusfisch.android.shadetasks.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ScheduleTest {
	@Test
	fun repeatingRuleIsDueEveryInterval() {
		val schedule = Schedule(listOf(Rule(dec(2), dec(2), Recurrence.WEEKLY)))
		assertEquals(listOf(2, 9, 16, 23, 30), (1..31).filter { schedule.isDue(dec(it)) })
		assertEquals(dec(9), schedule.lastDue(dec(15)))
		assertEquals(dec(16), schedule.lastDue(dec(16)))
		assertNull(schedule.lastDue(dec(1)))
	}

	@Test
	fun oneTimeRuleIsDueOnItsAnchorOnly() {
		val schedule = Schedule(listOf(Rule(dec(2), dec(2), Recurrence.NONE)))
		assertEquals(listOf(2), (1..31).filter { schedule.isDue(dec(it)) })
		assertEquals(dec(2), schedule.lastDue(dec(31)))
	}

	@Test
	fun laterRuleTakesOverFromItsDate() {
		val schedule = Schedule(
			listOf(
				Rule(dec(2), dec(2), Recurrence.DAILY),
				Rule(dec(11), dec(10), Recurrence.WEEKLY),
				Rule(dec(20), dec(19), Recurrence.NONE)
			)
		)
		assertEquals(
			(2..10) + 17,
			(1..31).filter { schedule.isDue(dec(it)) }
		)
		// Until the weekly rule is due, the daily one still has the latest date.
		assertEquals(dec(10), schedule.lastDue(dec(16)))
		assertEquals(dec(17), schedule.lastDue(dec(31)))
	}

	@Test
	fun endingRuleClosesEarlierRulesUntilANewOneApplies() {
		val schedule = Schedule(
			listOf(
				Rule(dec(2), dec(2), Recurrence.WEEKLY),
				Rule(dec(12), dec(12), Recurrence.NONE, ends = true),
				Rule(dec(20), dec(19), Recurrence.WEEKLY)
			)
		)
		assertEquals(listOf(2, 9, 26), (1..31).filter { schedule.isDue(dec(it)) })
		assertEquals(dec(9), schedule.lastDue(dec(11)))
		assertNull(schedule.lastDue(dec(12)))
		assertNull(schedule.lastDue(dec(25)))
		assertEquals(dec(26), schedule.lastDue(dec(26)))
	}

	@Test
	fun thirtyDaysUsesFixedIntervalsAcrossMonths() {
		val anchor = LocalDate.of(2028, 1, 31)
		val schedule = Schedule(listOf(Rule(anchor, anchor, Recurrence.EVERY_30_DAYS)))
		assertEquals(LocalDate.of(2028, 3, 1), schedule.lastDue(LocalDate.of(2028, 3, 30)))
		assertEquals(LocalDate.of(2028, 3, 31), schedule.lastDue(LocalDate.of(2028, 3, 31)))
	}

	private fun dec(day: Int) = LocalDate.of(2026, 12, day)
}
