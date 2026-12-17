package dev.kindly.assistant.core

import org.json.JSONException
import org.json.JSONObject

enum class Direction { UP, DOWN, LEFT, RIGHT }

/**
 * One step the planner asks for. The planner only ever proposes commands; the [SafetyGate]
 * decides whether each one runs.
 */
sealed interface Command {
    /** Set by the planner when it believes the step sends, pays, deletes or shares something. */
    val risky: Boolean get() = false

    data class Tap(val target: Int, override val risky: Boolean = false) : Command
    data class LongPress(val target: Int, override val risky: Boolean = false) : Command

    /** Tap a spot seen in the picture of the screen: 0 to 1000 across, 0 to 1000 down. */
    data class TapAt(val x: Int, val y: Int, override val risky: Boolean = false) : Command
    data class Type(val target: Int, val text: String, override val risky: Boolean = false) : Command
    data class PressEnter(override val risky: Boolean = false) : Command
    data class Scroll(val direction: Direction, val target: Int? = null) : Command
    data class OpenApp(val app: String) : Command
    data object Back : Command
    data object Home : Command
    data object Wait : Command
    /** Keep a lasting fact the owner stated, such as a name or a preference. Stored on the phone only. */
    data class Remember(val label: String, val note: String) : Command

    /** Ask the phone for one detail from the owner's profile, by its label. */
    data class Lookup(val what: String) : Command
    /** Jot down something read on screen that will be needed later in this same task, such as a price. */
    data class Note(val text: String) : Command
    /** Place an ordinary phone call to a contact, by name or by number. Always asks first. */
    data class Call(val who: String) : Command
    /** Use a connection: ask the phone directly instead of working through a screen. */
    data class Use(val connection: String, val action: String, val args: Map<String, String> = emptyMap()) : Command
    data class AskUser(val question: String) : Command
    data class Done(val summary: String) : Command

    /** True when the step refers to a numbered item, which is only meaningful on the screen it was planned on. */
    val pointsAtScreen: Boolean
        get() = this is Tap || this is LongPress || this is TapAt || this is Type || (this is Scroll && target != null)

    /** A short phrase for the user: what this step does, in words. */
    fun describe(screen: Screen): String {
        fun name(index: Int) = screen.element(index)?.label?.takeIf { it.isNotBlank() }?.let { "\"${it.take(40)}\"" }
            ?: "item $index"
        return when (this) {
            is Tap -> "tap ${name(target)}"
            is LongPress -> "long-press ${name(target)}"
            is TapAt -> screen.elementAt(x, y)?.label?.takeIf { it.isNotBlank() }?.let { "tap \"${it.take(40)}\"" } ?: "tap a spot on the screen"
            is Type -> "type \"${text.take(40)}\" into ${name(target)}"
            is PressEnter -> "press Enter"
            is Scroll -> "scroll ${direction.name.lowercase()}"
            is OpenApp -> "open $app"
            Back -> "go back"
            Home -> "go to the home screen"
            Wait -> "wait"
            is Remember -> "remember ${if (label.isBlank() || label == "note") "" else "$label: "}\"${note.take(60)}\""
            is Lookup -> "look up \"$what\" in your profile"
            is Note -> "note \"${text.take(70)}\""
            is Call -> "call $who"
            is Use -> {
                val known = Catalog.find(connection)
                val what = known?.action(action)?.does ?: action
                val detail = listOf("title", "time", "minutes", "start", "from", "label").mapNotNull { args[it]?.takeIf { v -> v.isNotBlank() } }.take(2).joinToString(", ")
                "${known?.label ?: connection}: $what" + if (detail.isBlank()) "" else " ($detail)"
            }
            is AskUser -> "ask you a question"
            is Done -> "finish"
        }
    }
}

/** Turns the planner's reply (one JSON object, possibly with stray text around it) into a [Command]. */
object CommandParser {
    fun parse(raw: String): Command? = parseAll(raw)?.firstOrNull()

    /** A reply is either one action, or {"actions":[...]} holding up to three. Null when nothing usable was found. */
    fun parseAll(raw: String): List<Command>? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val json = try {
            JSONObject(raw.substring(start, end + 1))
        } catch (e: JSONException) {
            return null
        }
        val several = json.optJSONArray("actions")
        if (several == null) return one(json)?.let { listOf(it) }
        val commands = (0 until several.length()).mapNotNull { several.optJSONObject(it)?.let(::one) }
        // If any step is unreadable, keep only those before it: never skip over a step and run what follows.
        val usable = (0 until several.length()).takeWhile { several.optJSONObject(it)?.let(::one) != null }.size
        return commands.take(usable).takeIf { it.isNotEmpty() }
    }

    private fun one(json: JSONObject): Command? {

        val risky = json.optBoolean("risky", false)
        val target = if (json.has("target") && !json.isNull("target")) json.optInt("target", -1).takeIf { it >= 0 } else null
        val text = json.string("text")
        val say = json.string("say")

        return when (json.optString("action").trim().lowercase()) {
            "tap" -> target?.let { Command.Tap(it, risky) }
            "long_press" -> target?.let { Command.LongPress(it, risky) }
            "tap_at" -> if (json.has("x") && json.has("y")) Command.TapAt(json.optInt("x").coerceIn(0, 1000), json.optInt("y").coerceIn(0, 1000), risky) else null
            "type" -> if (target != null && text != null) Command.Type(target, text, risky) else null
            "press_enter" -> Command.PressEnter(risky)
            "scroll" -> direction(json.string("direction"))?.let { Command.Scroll(it, target) }
            "open_app" -> json.string("app")?.takeIf { it.isNotBlank() }?.let { Command.OpenApp(it) }
            "back" -> Command.Back
            "home" -> Command.Home
            "wait" -> Command.Wait
            "call" -> (json.string("name") ?: text)?.trim()?.takeIf { it.isNotEmpty() }?.let { Command.Call(it) }
            "note" -> text?.trim()?.takeIf { it.isNotEmpty() }?.let { Command.Note(it) }
            "remember" -> text?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Command.Remember(json.string("label")?.trim()?.lowercase()?.takeIf { l -> l.isNotEmpty() } ?: "note", it)
            }
            "lookup" -> text?.trim()?.takeIf { it.isNotEmpty() }?.let { Command.Lookup(it) }
            "use" -> {
                val connection = json.string("connection")?.trim().orEmpty()
                val action = json.string("do")?.trim().orEmpty()
                val given = json.optJSONObject("args")
                val args = given?.keys()?.asSequence()?.associateWith { given.optString(it) }.orEmpty()
                if (connection.isEmpty() || action.isEmpty()) null else Command.Use(connection, action, args)
            }
            "ask_user" -> Command.AskUser(say?.takeIf { it.isNotBlank() } ?: "What should I do next?")
            "done" -> Command.Done(say?.takeIf { it.isNotBlank() } ?: "Done.")
            else -> null
        }
    }

    private fun direction(value: String?): Direction? =
        Direction.entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) }

    private fun JSONObject.string(key: String): String? = if (has(key) && !isNull(key)) optString(key) else null
}
