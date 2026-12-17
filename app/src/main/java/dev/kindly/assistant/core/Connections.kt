package dev.kindly.assistant.core

/**
 * Shortcuts into an allowed app. Kindly can always work an allowed app through its screen, as
 * its owner would. Where the phone offers a quicker, exact route for that kind of app, a
 * connection adds it: an event added without opening the calendar, a chat opened with the
 * message already written. The screen is still used for everything the shortcut cannot do.
 *
 * A connection is never a separate permission. It belongs to an app the owner has allowed and
 * switched shortcuts on for, and it goes exactly as far as that app's own level allows.
 */
enum class Reach { OFF, LOOK, ACT }

/** Works out, from the owner's allowed apps, how far each connection may go. */
object Reaches {
    /** An app that may only be looked at gives a connection that only reads; "never allow" changes does the same. */
    fun of(policy: AppPolicy): Reach = when {
        policy.connection.isBlank() || !policy.canRead -> Reach.OFF
        policy.canTap && !policy.blockSensitive -> Reach.ACT
        else -> Reach.LOOK
    }

    fun from(policies: List<AppPolicy>): Map<String, Reach> =
        policies.filter { it.connection.isNotBlank() }.groupBy { it.connection }.mapValues { (_, apps) -> apps.maxOf { of(it).ordinal }.let { Reach.entries[it] } }

    /** Connections whose app is set to ask before every step: there, every change asks, even a small one. */
    fun askAlways(policies: List<AppPolicy>): Set<String> =
        policies.filter { it.connection.isNotBlank() && it.confirmEveryStep }.map { it.connection }.toSet()
}

/**
 * One thing a connection can do. [changes] is true when it alters something; [asks] when the
 * owner is asked first every time.
 */
data class ConnectionAction(
    val name: String,
    val does: String,
    val args: String,
    val changes: Boolean,
    val asks: Boolean = changes,
    /** What it is called on the owner's screen. */
    val label: String = does.replaceFirstChar { it.uppercase() },
    /** True when it brings the app to the front, so the screen has to be looked at again afterwards. */
    val opens: Boolean = false,
)

data class Connection(val id: String, val label: String, val what: String, val actions: List<ConnectionAction>) {
    fun action(name: String): ConnectionAction? = actions.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    /** True when it has nothing to read, so "look only" would be the same as off. */
    val onlyActs: Boolean get() = actions.all { it.changes }

}

/** The connections Kindly knows. Adding one here and in the phone adapter is all a new one needs. */
object Catalog {
    val CALENDAR = Connection(
        "calendar", "Calendar", "Read your events and add new ones, without opening the calendar app.",
        listOf(
            ConnectionAction("list_events", "list the events from a day onwards", "\"from\": \"2026-01-31\" (optional, today if left out), \"days\": \"1\" (optional, up to 14)", changes = false, label = "See your events"),
            ConnectionAction("create_event", "add an event", "\"title\", \"start\": \"2026-01-31T15:00\", \"end\" (optional, one hour if left out), \"location\" (optional)", changes = true, label = "Add events"),
        ),
    )
    val CLOCK = Connection(
        "clock", "Clock", "Set alarms and timers in your phone's clock app.",
        listOf(
            ConnectionAction("set_alarm", "set an alarm", "\"time\": \"07:30\" (24-hour), \"label\" (optional)", changes = true, asks = false, label = "Set alarms"),
            ConnectionAction("set_timer", "start a timer", "\"minutes\": \"10\", \"label\" (optional)", changes = true, asks = false, label = "Start timers"),
        ),
    )
    // The ones below hand the app a finished job: the place to go, the message already written.
    // Anything that then needs pressing, such as Send, is still done on the screen and still asks.
    val MAPS = Connection(
        "maps", "Maps", "Start a route or look a place up, without typing into the map.",
        listOf(
            ConnectionAction("navigate", "start directions to a place", "\"to\": \"an address or a place name\"", changes = true, asks = false, label = "Start directions", opens = true),
            ConnectionAction("find", "show a place or a kind of place on the map", "\"what\": \"a place, or something like: petrol station near me\"", changes = true, asks = false, label = "Find places", opens = true),
        ),
    )
    val MUSIC = Connection(
        "music", "Music", "Play something by name, and pause, resume or skip, without opening the player.",
        listOf(
            ConnectionAction("play", "play music by name", "\"what\": \"a song, artist, album or mood\"", changes = true, asks = false, label = "Play by name"),
            ConnectionAction("pause", "pause what is playing", "none", changes = true, asks = false, label = "Pause"),
            ConnectionAction("resume", "carry on playing", "none", changes = true, asks = false, label = "Resume"),
            ConnectionAction("next", "skip to the next track", "none", changes = true, asks = false, label = "Next track"),
            ConnectionAction("previous", "go back a track", "none", changes = true, asks = false, label = "Previous track"),
        ),
    )
    val CONTACTS = Connection(
        "contacts", "Contacts", "Look up someone's number in your contacts.",
        listOf(
            ConnectionAction("find", "look up a contact's number", "\"name\": \"who to look for\"", changes = false, label = "Look up numbers"),
        ),
    )
    val WEB = Connection(
        "web", "Browser", "Open a web page or search the web in one step.",
        listOf(
            // A web address can carry anything in it, so the owner always sees it first.
            ConnectionAction("open", "open a web page", "\"url\": \"https://…\"", changes = true, asks = true, label = "Open pages", opens = true),
            ConnectionAction("search", "search the web", "\"query\"", changes = true, asks = false, label = "Search the web", opens = true),
        ),
    )
    val EMAIL = Connection(
        "email", "Email", "Open a new email already filled in. You still see it, and sending still asks.",
        listOf(
            ConnectionAction("compose", "open a new email already written, ready to send", "\"to\": \"an email address\" (optional), \"subject\", \"body\"", changes = true, asks = false, label = "Write an email", opens = true),
        ),
    )
    val MESSAGES = Connection(
        "messages", "Messages", "Open a text message already written to the right person. Sending still asks.",
        listOf(
            ConnectionAction("compose", "open a text message already written, ready to send", "\"to\": \"a contact's name or a number\", \"text\"", changes = true, asks = false, label = "Write a text", opens = true),
        ),
    )
    val WHATSAPP = Connection(
        "whatsapp", "WhatsApp", "Jump straight to someone's chat with the message already written. Sending still asks.",
        listOf(
            ConnectionAction("chat", "open someone's chat, with a message already written if one is given", "\"to\": \"a contact's name or a number\", \"text\" (optional)", changes = true, asks = false, label = "Open a chat", opens = true),
        ),
    )
    val SEARCH = Connection(
        "search", "Search in the app", "Jump straight to this app's search results, without tapping the search box and typing.",
        listOf(
            ConnectionAction("find", "search inside the app", "\"query\": \"what to look for\"", changes = true, asks = false, label = "Search inside the app", opens = true),
        ),
    )
    val ALL = listOf(CALENDAR, CLOCK, MAPS, MUSIC, CONTACTS, WEB, EMAIL, MESSAGES, WHATSAPP, SEARCH)

    fun find(id: String): Connection? = ALL.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) || it.label.equals(id.trim(), ignoreCase = true) }

    /** What the planner is told: only the connections that are on, and only what each may do. */
    fun describe(reach: Map<String, Reach>): List<String> = ALL.mapNotNull { connection ->
        val level = reach[connection.id] ?: Reach.OFF
        val usable = connection.actions.filter { level == Reach.ACT || (level == Reach.LOOK && !it.changes) }
        if (usable.isEmpty()) null
        else "${connection.id}: " + usable.joinToString("; ") { "${it.name} {${it.args}} to ${it.does}" + if (it.asks) " (the owner is asked first)" else "" }
    }
}

/**
 * The phone's side of the connections. [app] is the allowed app the connection belongs to, so a
 * job is always handed to that app and no other. Returns a short result for the planner, or "failed: …".
 */
fun interface Connections {
    suspend fun run(connection: String, action: String, args: Map<String, String>, app: String): String

    companion object {
        val None = Connections { _, _, _, _ -> "failed: connections are not available" }
    }
}
