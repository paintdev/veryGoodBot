package de.kizzyjune

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

object KizzysNotSoGreatDateTimeThing {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH)

    fun currentDateTime(on: Boolean): String = format(LocalDateTime.now(), on)

    internal fun format(dateTime: LocalDateTime, on: Boolean): String {
        val date = dateTime.toLocalDate()
        val month = date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val day = date.dayOfMonth
        val daySuffix = when {
            day % 100 in 11..13 -> "th"
            day % 10 == 1 -> "st"
            day % 10 == 2 -> "nd"
            day % 10 == 3 -> "rd"
            else -> "th"
        }
        val separator = if (on) " on " else ", "

        return "${dateTime.format(timeFormatter)}$separator$month $day$daySuffix, ${date.year}"
    }
}
