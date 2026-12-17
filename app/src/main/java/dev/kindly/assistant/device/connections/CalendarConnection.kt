package dev.kindly.assistant.device.connections

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.provider.CalendarContract
import dev.kindly.assistant.core.Catalog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

/** The calendar, through Android's shared calendar store: every calendar app on the phone shows the same events. */
internal object CalendarConnection : PhoneConnection {
    override val info = Catalog.CALENDAR

    override fun offeredBy(phone: Phone, pkg: String) =
        phone.isA(pkg, Intent.CATEGORY_APP_CALENDAR) || phone.views(pkg, "content://com.android.calendar/time/0")

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String = when (action) {
        "list_events" -> list(phone, args)
        "create_event" -> create(phone, args)
        else -> "failed: there is no such action"
    }

    private fun list(phone: Phone, args: Map<String, String>): String {
        if (!phone.may(Manifest.permission.READ_CALENDAR)) return NO_PERMISSION
        val from = args["from"]?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it.trim().take(10)) }.getOrNull() ?: return "failed: \"from\" must look like 2026-01-31" }
            ?: LocalDate.now()
        val days = (args["days"]?.trim()?.toIntOrNull() ?: 1).coerceIn(1, 14)
        val zone = ZoneId.systemDefault()
        val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = from.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
            it.build()
        }
        val columns = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION,
        )
        val lines = ArrayList<String>()
        phone.context.contentResolver.query(uri, columns, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { rows ->
            while (rows.moveToNext() && lines.size < MAX_EVENTS) {
                val title = rows.getString(0).orEmpty().ifBlank { "(no title)" }
                val start = Instant.ofEpochMilli(rows.getLong(1)).atZone(zone)
                val finish = Instant.ofEpochMilli(rows.getLong(2)).atZone(zone)
                val allDay = rows.getInt(3) == 1
                val where = rows.getString(4).orEmpty()
                lines += buildString {
                    append(start.format(DAY)).append(' ')
                    append(if (allDay) "all day" else "${start.format(TIME)} to ${finish.format(TIME)}")
                    append(": ").append(title.take(80))
                    if (where.isNotBlank()) append(" (at ${where.take(60)})")
                }
            }
        }
        val span = if (days == 1) "on ${from.format(DAY)}" else "in the $days days from ${from.format(DAY)}"
        return if (lines.isEmpty()) "ok, no events $span" else "ok, ${lines.size} events $span:\n" + lines.joinToString("\n")
    }

    private fun create(phone: Phone, args: Map<String, String>): String {
        if (!phone.may(Manifest.permission.WRITE_CALENDAR) || !phone.may(Manifest.permission.READ_CALENDAR)) return NO_PERMISSION
        val title = args["title"]?.trim().orEmpty()
        if (title.isEmpty()) return "failed: an event needs a \"title\""
        val start = args["start"]?.let(::dateTime) ?: return "failed: \"start\" must look like 2026-01-31T15:00"
        val end = args["end"]?.takeIf { it.isNotBlank() }?.let { dateTime(it) ?: return "failed: \"end\" must look like 2026-01-31T16:00" } ?: start.plusHours(1)
        if (!end.isAfter(start)) return "failed: the end must be after the start"
        if (java.time.Duration.between(start, end).toDays() > 31) return "failed: that event would last more than a month. Check the dates."
        if (start.isBefore(LocalDateTime.now().minusDays(1))) return "failed: that start is in the past (${start.format(DAY)}). Work the date out again from \"Now\"."
        val calendar = writable(phone) ?: return "failed: no calendar on this phone can be written to"
        val zone = ZoneId.systemDefault()
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendar)
            put(CalendarContract.Events.TITLE, title.take(200))
            put(CalendarContract.Events.DTSTART, start.atZone(zone).toInstant().toEpochMilli())
            put(CalendarContract.Events.DTEND, end.atZone(zone).toInstant().toEpochMilli())
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            args["location"]?.trim()?.takeIf { it.isNotEmpty() }?.let { put(CalendarContract.Events.EVENT_LOCATION, it.take(200)) }
        }
        phone.context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values) ?: return "failed: the calendar did not accept the event"
        return "ok, added \"$title\" on ${start.format(DAY)} from ${start.format(TIME)} to ${end.format(TIME)}"
    }

    /**
     * The calendar a new event should go in: one the owner can see and that is kept in step with
     * their account, their main one first. An event put in a hidden or phone-only calendar would
     * seem to vanish.
     */
    private fun writable(phone: Phone): Long? {
        val columns = arrayOf(
            CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.SYNC_EVENTS,
            CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.Calendars.OWNER_ACCOUNT, CalendarContract.Calendars.ACCOUNT_NAME,
        )
        val where = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${CalendarContract.Calendars.VISIBLE} = 1"
        val needed = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        var best: Long? = null
        var bestScore = -1
        phone.context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, columns, where, needed, null)?.use { rows ->
            while (rows.moveToNext()) {
                val synced = rows.getInt(2) == 1
                val local = rows.getString(3).orEmpty() == CalendarContract.ACCOUNT_TYPE_LOCAL
                // The owner's own calendar in an account, as opposed to a shared, holiday or birthday one.
                val own = rows.getString(4).orEmpty().equals(rows.getString(5).orEmpty(), ignoreCase = true)
                val score = (if (rows.getInt(1) == 1) 8 else 0) + (if (own) 4 else 0) + (if (synced) 2 else 0) + (if (!local) 1 else 0)
                if (score > bestScore) {
                    bestScore = score
                    best = rows.getLong(0)
                }
            }
        }
        return best
    }

    private fun dateTime(text: String): LocalDateTime? {
        val clean = text.trim().replace(' ', 'T')
        runCatching { LocalDateTime.parse(clean) }.getOrNull()?.let { return it }
        runCatching { LocalDateTime.parse(clean.take(16)) }.getOrNull()?.let { return it }
        // "2026-01-31T3pm" or "2026-01-31T15": a date with a looser time.
        val date = runCatching { LocalDate.parse(clean.take(10)) }.getOrNull() ?: return null
        val time = ClockConnection.clockTime(clean.drop(10).trimStart('T', ' ')) ?: return null
        return date.atTime(time)
    }

    private const val MAX_EVENTS = 30
    private const val NO_PERMISSION = "failed: Kindly has not been given calendar permission. The owner can grant it in Kindly's Apps tab."
    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
}
