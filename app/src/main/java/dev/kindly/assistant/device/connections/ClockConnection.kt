package dev.kindly.assistant.device.connections

import android.content.Intent
import android.provider.AlarmClock
import dev.kindly.assistant.core.Catalog
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Alarms and timers, by sending the phone's clock app the standard request for one. */
internal object ClockConnection : PhoneConnection {
    override val info = Catalog.CLOCK

    override fun offeredBy(phone: Phone, pkg: String) =
        phone.handles(pkg, Intent(AlarmClock.ACTION_SET_ALARM)) || phone.handles(pkg, Intent(AlarmClock.ACTION_SHOW_ALARMS))

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String = when (action) {
        "set_alarm" -> alarm(phone, args, app)
        "set_timer" -> timer(phone, args, app)
        else -> "failed: there is no such action"
    }

    /** Goes to the clock app the owner allowed, so the phone never has to ask which one; any clock app otherwise. */
    private fun deliver(phone: Phone, intent: Intent, app: String): Boolean =
        (app.isNotBlank() && phone.send(Intent(intent).setPackage(app))) || phone.send(intent)

    private fun alarm(phone: Phone, args: Map<String, String>, app: String): String {
        val time = args["time"]?.let(::clockTime) ?: return "failed: \"time\" must look like 07:30, in 24-hour time"
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, time.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, time.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        args["label"]?.trim()?.takeIf { it.isNotEmpty() }?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it.take(80)) }
        return if (deliver(phone, intent, app)) "ok, alarm set for ${time.format(TIME)}" else NO_CLOCK
    }

    private fun timer(phone: Phone, args: Map<String, String>, app: String): String {
        val minutes = args["minutes"]?.trim()?.toDoubleOrNull()
        val seconds = when {
            minutes != null -> (minutes * 60).toInt()
            else -> args["seconds"]?.trim()?.toIntOrNull() ?: return "failed: \"minutes\" must be a number"
        }
        if (seconds !in 1..86_400) return "failed: a timer runs for between a second and a day"
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        args["label"]?.trim()?.takeIf { it.isNotEmpty() }?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it.take(80)) }
        val words = if (seconds % 60 == 0) "${seconds / 60} minutes" else "$seconds seconds"
        return if (deliver(phone, intent, app)) "ok, timer started for $words" else NO_CLOCK
    }

    /** Reads "07:30", "7:30", "0730", "7:30 am" and "7 pm". */
    internal fun clockTime(text: String): LocalTime? {
        val clean = text.trim().lowercase().replace(".", "")
        val pm = clean.endsWith("pm")
        val am = clean.endsWith("am")
        val digits = clean.removeSuffix("pm").removeSuffix("am").trim()
        val parts = when {
            ':' in digits -> digits.split(':')
            digits.length in 3..4 && digits.all { it.isDigit() } -> listOf(digits.dropLast(2), digits.takeLast(2))
            else -> listOf(digits, "0")
        }
        var hour = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
        val minute = parts.getOrNull(1)?.trim()?.take(2)?.toIntOrNull() ?: return null
        if (pm && hour < 12) hour += 12
        if (am && hour == 12) hour = 0
        return if (hour in 0..23 && minute in 0..59) LocalTime.of(hour, minute) else null
    }

    private const val NO_CLOCK = "failed: this phone has no clock app that accepts alarms from other apps"
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
}
