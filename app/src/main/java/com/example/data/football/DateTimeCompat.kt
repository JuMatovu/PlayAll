package com.example.data.football

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class DateChipOption(
    val yyyyMmDd: String,
    val espnDateParam: String,
    val label: String,
    val isToday: Boolean
)

/**
 * API-24-compatible date & timezone helper (works cleanly across Android 7–16 without desugaring).
 * Explicitly supports switching between device TimeZone and "Africa/Kampala" (EAT UTC+3)
 * and guarantees accurate day rollover (e.g., 2026-12-12T21:30:00Z -> 2026-12-13 00:30 EAT).
 */
object DateTimeCompat {

    fun resolveTimeZone(preference: String): TimeZone {
        return if (preference.equals("DEVICE", ignoreCase = true) || preference.isBlank()) {
            TimeZone.getDefault()
        } else {
            TimeZone.getTimeZone(preference)
        }
    }

    fun formatYyyyMmDd(epochMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = timeZone
        return sdf.format(Date(epochMs))
    }

    fun toEspnDateParam(yyyyMmDd: String): String = yyyyMmDd.replace("-", "")

    fun dayBoundsMs(yyyyMmDd: String, timeZone: TimeZone = TimeZone.getDefault()): Pair<Long, Long> {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            this.timeZone = timeZone
            isLenient = false
        }
        val parsed = runCatching { sdf.parse(yyyyMmDd) }.getOrNull() ?: Date()
        val cal = Calendar.getInstance(timeZone).apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_MONTH, 1)
        val end = cal.timeInMillis - 1L
        return start to end
    }

    fun buildDateStrip(
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        daysBack: Int = 2,
        daysForward: Int = 5
    ): List<DateChipOption> {
        val todayKey = formatYyyyMmDd(nowMs, timeZone)
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, -daysBack)
        }
        val labelFmt = SimpleDateFormat("EEE d", Locale.getDefault()).apply {
            this.timeZone = timeZone
        }
        val out = ArrayList<DateChipOption>(daysBack + daysForward + 1)
        for (offset in -daysBack..daysForward) {
            val key = formatYyyyMmDd(cal.timeInMillis, timeZone)
            val label = when (offset) {
                -1 -> "Yesterday"
                0 -> "Today"
                1 -> "Tomorrow"
                else -> labelFmt.format(cal.time)
            }
            out.add(
                DateChipOption(
                    yyyyMmDd = key,
                    espnDateParam = toEspnDateParam(key),
                    label = label,
                    isToday = key == todayKey
                )
            )
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return out
    }

    fun shiftDate(yyyyMmDd: String, deltaDays: Int, timeZone: TimeZone = TimeZone.getDefault()): String {
        val (start, _) = dayBoundsMs(yyyyMmDd, timeZone)
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = start + 12L * 3600_000L
            add(Calendar.DAY_OF_MONTH, deltaDays)
        }
        return formatYyyyMmDd(cal.timeInMillis, timeZone)
    }

    fun formatKickoffTime(epochMs: Long, timeZone: TimeZone = TimeZone.getDefault(), includeDay: Boolean = false): String {
        if (epochMs <= 0L) return "TBD"
        val pattern = if (includeDay) "EEE HH:mm" else "HH:mm"
        val fmt = SimpleDateFormat(pattern, Locale.getDefault()).apply {
            this.timeZone = timeZone
        }
        return fmt.format(Date(epochMs))
    }

    fun formatRelativeAge(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return "never synced"
        val diffMin = ((nowMs - timestampMs).coerceAtLeast(0L)) / 60_000L
        return when {
            diffMin < 1L -> "just now"
            diffMin < 60L -> "${diffMin}m ago"
            diffMin < 1440L -> "${diffMin / 60L}h ago"
            else -> "${diffMin / 1440L}d ago"
        }
    }
}
