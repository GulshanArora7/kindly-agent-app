package dev.kindly.assistant.core

/** How the assistant should sound. */
enum class Tone(val label: String, val instruction: String) {
    FRIENDLY("Friendly", "warm and conversational"),
    FORMAL("Formal", "polite and formal"),
    BRIEF("Brief", "as short as possible"),
}

/** The language the assistant should answer in. */
enum class ReplyLanguage(val label: String, val instruction: String) {
    MATCH("Same as I speak", "the language the owner used"),
    ENGLISH("English", "English"),
    HINDI("Hindi", "Hindi"),
    HINGLISH("Hinglish", "mixed Hindi and English, written in Latin letters"),
}

enum class EntryKind { PERSON, THING }

/**
 * One thing the owner has told Kindly: a person ("wife" -> "Priya Sharma") or anything else
 * ("home" -> an address). A [private] entry is never sent to a model and never listed to one;
 * it is only used on the phone, for example to find the right contact to call.
 */
data class ProfileEntry(
    val label: String,
    val value: String,
    val kind: EntryKind = EntryKind.THING,
    val private: Boolean = false,
)

data class Profile(
    val name: String = "",
    val callMe: String = "",
    val tone: Tone = Tone.FRIENDLY,
    val language: ReplyLanguage = ReplyLanguage.MATCH,
    val entries: List<ProfileEntry> = emptyList(),
    /** Let the assistant address the owner by [displayName]. That one word is then sent with each request. */
    val useName: Boolean = true,
) {
    /** What to call the owner: their chosen name, or their first name. */
    val displayName: String get() = callMe.trim().ifBlank { name.trim().substringBefore(' ') }
}

/** Where the profile is kept. On a phone this is encrypted storage. */
interface ProfileSource {
    fun profile(): Profile
    fun add(entry: ProfileEntry)

    object None : ProfileSource {
        override fun profile() = Profile()
        override fun add(entry: ProfileEntry) {}
    }
}

/**
 * Decides, on the phone, which parts of the profile a request needs. Nothing is sent to a model
 * unless this picks it: the default for every entry is to stay behind.
 */
object Disclosure {
    // Words that mean the same person or place, so "mom" finds the entry saved as "mother".
    private val SAME = listOf(
        setOf("wife", "biwi", "patni", "spouse", "partner", "missus"),
        setOf("husband", "pati", "spouse", "partner"),
        setOf("mother", "mom", "mum", "mummy", "mumma", "maa", "ma", "mama"),
        setOf("father", "dad", "daddy", "papa", "pitaji", "baba"),
        setOf("brother", "bhai", "bhaiya", "bro"),
        setOf("sister", "didi", "behen", "sis"),
        setOf("son", "beta"),
        setOf("daughter", "beti"),
        setOf("home", "house", "ghar"),
        setOf("work", "office", "workplace"),
        setOf("boss", "manager"),
    )
    private val RELATIONS = SAME.take(8).flatten().toSet() + setOf("boss", "manager", "friend", "colleague", "uncle", "aunt")
    private val NAME_NEEDED = Regex("\\b(my name|sign|signed|signature|from me|introduce|who am i|regards|on my behalf)\\b", RegexOption.IGNORE_CASE)
    private val FILLER = setOf("the", "and", "for", "with", "that", "this", "from", "have", "what", "your", "about", "note", "please")

    private fun words(text: String): Set<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }.toSet()

    /** Every word that should bring this entry up. */
    private fun keys(entry: ProfileEntry): Set<String> {
        val own = words(entry.label)
        val alike = SAME.filter { group -> own.any { it in group } }.flatten()
        val named = if (entry.kind == EntryKind.PERSON) words(entry.value).filter { it.length >= 3 } else emptyList()
        // A free-form note has no real label, so its own words are what find it.
        val noteWords = if (entry.label.equals("note", ignoreCase = true)) words(entry.value).filter { it.length > 3 && it !in FILLER } else emptyList()
        return (own + alike + named + noteWords).filter { it !in FILLER }.toSet()
    }

    private fun matches(entry: ProfileEntry, text: String): Boolean {
        val said = words(text)
        return keys(entry).any { it in said } || (entry.label.contains(' ') && text.contains(entry.label, ignoreCase = true))
    }

    /** The entries this request mentions, and so needs. Private ones are never included. */
    fun relevant(profile: Profile, text: String): List<ProfileEntry> =
        profile.entries.filter { !it.private && matches(it, text) }

    /** What the model may ask for by name: the labels of everything not private, without any values. */
    fun labels(profile: Profile, already: Collection<ProfileEntry> = emptyList()): List<String> =
        profile.entries.filter { !it.private && it !in already && !it.label.equals("note", ignoreCase = true) }.map { it.label }.distinct()

    /** Answers a request from the model for one detail. Private entries are never returned. */
    fun lookup(profile: Profile, query: String): List<ProfileEntry> =
        profile.entries.filter { !it.private && (matches(it, query) || it.label.equals(query.trim(), ignoreCase = true)) }

    /** The owner's name is sent only when the request is about who they are or needs signing. */
    fun needsName(text: String): Boolean = NAME_NEEDED.containsMatchIn(text)

    /** Turns "wife" into the saved name, on the phone only. Private entries count here, since nothing leaves. */
    fun localName(profile: Profile, who: String): String? =
        profile.entries.firstOrNull { it.kind == EntryKind.PERSON && matches(it.copy(private = false), who) }?.value

    private val OWNED = Regex("\\b(?:my|meri|mera|mere|apni|apne|apna)\\s+(\\p{L}+)", RegexOption.IGNORE_CASE)
    private val REACHED = Regex("\\b(?:call|ring|phone|dial|message|text|msg|whatsapp|email|mail)\\s+(\\p{L}+)", RegexOption.IGNORE_CASE)
    /**
     * A person the request refers to by relation ("my wife", "call mom") whom the profile cannot
     * name. Returns the word that was said, so the owner can be asked who that is.
     */
    fun unknownPerson(profile: Profile, text: String): String? =
        (OWNED.findAll(text) + REACHED.findAll(text))
            .map { it.groupValues[1].lowercase() }
            .firstOrNull { it in RELATIONS && localName(profile, it) == null }

    fun isRelation(label: String): Boolean = words(label).any { it in RELATIONS }

    fun line(entry: ProfileEntry): String = if (entry.label.equals("note", ignoreCase = true)) entry.value else "${entry.label}: ${entry.value}"
}
