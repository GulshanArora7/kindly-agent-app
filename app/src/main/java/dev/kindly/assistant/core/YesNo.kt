package dev.kindly.assistant.core

/**
 * Reads a spoken answer to an Allow / Cancel prompt. Null means it was neither a clear yes nor a
 * clear no.
 *
 * An answer is a few words and nothing else. Speech that merely contains "right" or "send"
 * somewhere, such as a television or people talking nearby, is not an answer and is ignored:
 * the whole of what was heard has to be a yes or a no.
 */
object YesNo {
    /** The words to expect in an answer. Told to the speech engine, which is far better at short words it expects. */
    val EXPECTED = listOf("yes", "no", "okay", "cancel", "go ahead", "stop", "haan", "nahi")

    /** Longer than this is conversation, not an answer. */
    private const val MAX_WORDS = 6

    // Any one of these in a short answer makes it a no, so "yes, no, wait" is never a yes.
    private val NO = setOf(
        "no", "nope", "nah", "cancel", "stop", "don't", "dont", "not", "never", "wait",
        "nahi", "nahin", "nai", "mat", "ruko", "rehne",
    )
    private val YES = setOf(
        "yes", "yeah", "yea", "yep", "yup", "ya", "yah", "ok", "okay", "sure", "allow", "allowed", "confirm", "confirmed",
        "correct", "proceed", "approve", "approved", "absolutely", "definitely", "haan", "han", "haa", "ji", "chalo",
    )

    // Short ways of agreeing that have no "yes" word in them.
    private val YES_PHRASES = setOf(
        "go ahead", "go on", "do it", "do that", "send", "send it", "call", "please do", "of course",
        "theek hai", "thik hai", "kar do", "bhej do",
    )

    // Words that may sit beside a yes without changing it: "yes please go ahead and send it".
    private val FILLER = setOf(
        "please", "go", "ahead", "on", "do", "it", "that", "send", "call", "and", "of", "course", "right",
        "kindly", "thanks", "thank", "you", "kar", "bhej", "hai", "theek", "thik",
    )

    // Hindi in Devanagari.
    private val NO_HI = listOf("नहीं", "नही", "मत", "रुको", "रद्द", "रहने दो")
    private val YES_HI = listOf("हाँ", "हां", "हा", "जी", "ठीक है", "कर दो", "भेज दो", "चलो")

    fun parse(spoken: String): Boolean? {
        val words = spoken.lowercase().replace('’', '\'').split(Regex("[^\\p{L}\\p{M}\\p{N}']+")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > MAX_WORDS) return null
        if (words.any { it in NO } || NO_HI.any { spoken.contains(it) }) return false
        if (YES_HI.any { spoken.contains(it) }) return true
        if (words.joinToString(" ") in YES_PHRASES) return true
        return if (words.any { it in YES } && words.all { it in YES || it in FILLER }) true else null
    }
}
