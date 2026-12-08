package edu.virginia.cs4720.crew.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Day and week keys stored in Firestore.
 *  - day:    "yyyy-MM-dd" in the device's local time zone
 *  - weekId: the Monday that starts the week, also "yyyy-MM-dd" (leaderboard resets Monday)
 */
object Dates {
    private val iso: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun today(): LocalDate = LocalDate.now()

    fun dayKey(date: LocalDate = today()): String = date.format(iso)

    fun weekStart(date: LocalDate = today()): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun weekId(date: LocalDate = today()): String = dayKey(weekStart(date))

    /** e.g. "Nov 9–15" or "Nov 30–Dec 6". */
    fun weekLabel(date: LocalDate = today()): String {
        val start = weekStart(date)
        val end = start.plusDays(6)
        val month = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
        return if (start.month == end.month) {
            "${start.format(month)}–${end.dayOfMonth}"
        } else {
            "${start.format(month)}–${end.format(month)}"
        }
    }
}
