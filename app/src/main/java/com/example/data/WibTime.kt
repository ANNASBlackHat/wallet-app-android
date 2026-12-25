package com.example.data

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

object WibTime {
    val wibZone: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")
    private val idLocale = Locale.Builder().setLanguage("id").setRegion("ID").build()

    fun calendarAt(epochMs: Long): Calendar =
        Calendar.getInstance(wibZone).apply { timeInMillis = epochMs }

    fun yearMonth(epochMs: Long): String {
        val cal = calendarAt(epochMs)
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        return String.format(Locale.US, "%04d-%02d", year, month)
    }

    fun dayOfMonth(epochMs: Long): Int =
        calendarAt(epochMs).get(Calendar.DAY_OF_MONTH)

    fun hourOfDay(epochMs: Long): Int =
        calendarAt(epochMs).get(Calendar.HOUR_OF_DAY)

    /** 1 = Monday .. 7 = Sunday in WIB, matching rule schema. */
    fun weekdayIso(epochMs: Long): Int {
        return when (calendarAt(epochMs).get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            Calendar.SUNDAY -> 7
            else -> 1
        }
    }

    fun isSameWibDay(aMs: Long, bMs: Long): Boolean {
        val ca = calendarAt(aMs)
        val cb = calendarAt(bMs)
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) &&
            ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }

    fun previousYearMonth(yearMonth: String): String {
        val parts = yearMonth.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: 2026
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 1
        return if (m <= 1) {
            String.format(Locale.US, "%04d-12", y - 1)
        } else {
            String.format(Locale.US, "%04d-%02d", y, m - 1)
        }
    }

    fun daysInMonth(yearMonth: String): Int {
        val parts = yearMonth.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: return 30
        val m = (parts.getOrNull(1)?.toIntOrNull() ?: return 30) - 1
        val cal = Calendar.getInstance(wibZone).apply {
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    fun elapsedDaysInMonth(yearMonth: String, nowMs: Long = System.currentTimeMillis()): Int {
        val currentYm = yearMonth(nowMs)
        return if (yearMonth == currentYm) {
            dayOfMonth(nowMs).coerceAtLeast(1)
        } else {
            daysInMonth(yearMonth).coerceAtLeast(1)
        }
    }

    fun formatIdr(amount: Double, currencyPrefix: String = "Rp"): String {
        val formatter = NumberFormat.getNumberInstance(idLocale).apply {
            maximumFractionDigits = 0
            minimumFractionDigits = 0
        }
        val rounded = amount.roundToLong()
        return "$currencyPrefix ${formatter.format(rounded)}"
    }

    fun formatTimeWib(epochMs: Long): String {
        val fmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = wibZone }
        return "${fmt.format(Date(epochMs))} WIB"
    }

    fun formatDateTimeWib(epochMs: Long): String {
        val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US).apply { timeZone = wibZone }
        return "${fmt.format(Date(epochMs))} WIB"
    }

    fun formatMonthLabel(yearMonth: String): String {
        val parts = yearMonth.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: return yearMonth
        val m = (parts.getOrNull(1)?.toIntOrNull() ?: return yearMonth) - 1
        val cal = Calendar.getInstance(wibZone).apply {
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val fmt = SimpleDateFormat("MMMM yyyy", Locale.US).apply { timeZone = wibZone }
        return fmt.format(cal.time)
    }
}
