package dev.kindly.assistant.core

/**
 * Hides the most damaging things before anything is planned on, logged or sent to a model. It
 * runs on the phone, on every piece of text that is about to leave it: what is on screen, what
 * the owner asked, what a connection returned, and the notes kept during a task.
 *
 * Always hidden: payment card numbers, one-time codes and PINs, bank and identity numbers,
 * passwords written out in text, and keys or tokens. With [strict] set, phone numbers and email
 * addresses are hidden as well.
 *
 * It is a safety net, not a guarantee. The allowed list is what keeps private apps away from the
 * model in the first place; this catches what turns up inside the apps that are allowed.
 */
object Redactor {
    private val CARD = Regex("(?<!\\d)\\d(?:[ -]?\\d){12,18}(?!\\d)")

    // Short numbers are only codes when the text around them says so ("Your OTP is 482913").
    private val CODE_CONTEXT = Regex(
        "\\b(otp|code|pin|mpin|passcode|verification|one[- ]time|cvv|cvc|ओटीपी|कोड|पिन)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val CODE = Regex("(?<!\\d)\\d{3,8}(?!\\d)")

    // Bank and identity numbers: hidden when the text says that is what they are.
    private val ID_CONTEXT = Regex(
        "\\b(account\\s*(?:no|number|num)?|a/c|acct|iban|ifsc|routing|sort\\s*code|swift|aadhaar|aadhar|uidai|pan|passport|" +
            "ssn|social\\s*security|national\\s*id|driving\\s*licen[cs]e|licen[cs]e\\s*(?:no|number)|tax\\s*id|upi\\s*id|खाता|आधार|पैन)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val ID_VALUE = Regex("(?<![\\p{L}\\d])(?=[A-Z0-9 -]*\\d)[A-Z0-9](?:[ -]?[A-Z0-9]){5,33}(?![\\p{L}\\d])")

    // Some have a shape that gives them away without any label.
    private val PAN = Regex("\\b[A-Z]{5}\\d{4}[A-Z]\\b")
    private val IBAN = Regex("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,4})?\\b")
    private val AADHAAR = Regex("(?<!\\d)[2-9]\\d{3} \\d{4} \\d{4}(?!\\d)")
    private val UPI = Regex("\\b[\\w.-]{2,}@(?:ok[a-z]+|ybl|ibl|axl|upi|paytm|apl|oksbi|okaxis|okhdfcbank|okicici)\\b", RegexOption.IGNORE_CASE)

    // A password or secret written out after its label: "password: hunter2", "pwd = …".
    private val SECRET_LABELLED = Regex(
        "\\b(password|passwd|pwd|pass\\s*phrase|secret|api[ _-]?key|access[ _-]?key|auth[ _-]?token|token|पासवर्ड)\\b(\\s*[:=]\\s*|\\s+is\\s+)(\\S{4,})",
        RegexOption.IGNORE_CASE,
    )
    private val BEARER = Regex("\\bBearer\\s+\\S{8,}")

    // Keys and tokens with a known shape, or simply too long and random to be anything else.
    private val SECRET_SHAPED = Regex(
        "\\b(?:sk|pk|rk)-[A-Za-z0-9_-]{16,}\\b|\\bgsk_[A-Za-z0-9]{16,}\\b|\\bgh[pousr]_[A-Za-z0-9]{20,}\\b|\\bAKIA[0-9A-Z]{16}\\b|" +
            "\\bAIza[0-9A-Za-z_-]{30,}\\b|\\bxox[abprs]-[A-Za-z0-9-]{10,}\\b|\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,}\\b|" +
            "(?<![A-Za-z0-9])(?=[A-Za-z0-9+/_-]*\\d)(?=[A-Za-z0-9+/_-]*[A-Za-z])[A-Za-z0-9+/_-]{40,}(?![A-Za-z0-9])",
    )

    // Only in strict mode: these are often needed to get a task done, so hiding them is the owner's choice.
    private val EMAIL = Regex("\\b[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+\\b")
    private val PHONE = Regex("(?<![\\w.])\\+?\\d(?:[ ().-]?\\d){8,13}(?![\\w.])")

    fun text(value: String, strict: Boolean = false): String {
        if (value.length < 4) return value
        var out = value
        if (out.any { it.isDigit() }) {
            out = CARD.replace(out) { if (luhn(it.value.filter { c -> c.isDigit() })) "[card number hidden]" else it.value }
            out = IBAN.replace(out) { if (iban(it.value)) "[bank account hidden]" else it.value }
            out = PAN.replace(out, "[ID number hidden]")
            out = AADHAAR.replace(out, "[ID number hidden]")
            if (ID_CONTEXT.containsMatchIn(out)) {
                out = ID_VALUE.replace(out) { if (it.value.count { c -> c.isDigit() } >= 4) "[number hidden]" else it.value }
            }
            if (CODE_CONTEXT.containsMatchIn(out)) out = CODE.replace(out, "[code hidden]")
        }
        out = UPI.replace(out, "[payment ID hidden]")
        out = SECRET_LABELLED.replace(out) {
            // "The password is empty" is a sentence, not a password: after "is", only something that looks like one is hidden.
            val spoken = it.groupValues[2].contains("is")
            val value = it.groupValues[3]
            if (spoken && value.all { c -> c.isLetter() }) it.value else "${it.groupValues[1]}${it.groupValues[2]}[hidden]"
        }
        out = BEARER.replace(out, "Bearer [key hidden]")
        out = SECRET_SHAPED.replace(out, "[key hidden]")
        if (strict) {
            out = EMAIL.replace(out, "[email hidden]")
            out = PHONE.replace(out) { if (it.value.count { c -> c.isDigit() } >= 9) "[phone number hidden]" else it.value }
        }
        return out
    }

    /** Masks everything readable on a screen: the text of each item and the hint inside a field. */
    fun screen(screen: Screen, strict: Boolean = false): Screen {
        val masked = screen.elements.map { element ->
            val text = text(element.text, strict)
            val hint = text(element.hint, strict)
            if (text == element.text && hint == element.hint) element else element.copy(text = text, hint = hint)
        }
        return screen.copy(elements = masked)
    }

    /** The checksum real card numbers satisfy; it keeps phone numbers and order ids from being masked. */
    private fun luhn(digits: String): Boolean {
        var sum = 0
        var double = false
        for (i in digits.indices.reversed()) {
            var d = digits[i] - '0'
            if (double) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            double = !double
        }
        return sum % 10 == 0
    }

    /** The checksum real international bank account numbers satisfy. */
    private fun iban(value: String): Boolean {
        val plain = value.filter { it.isLetterOrDigit() }.uppercase()
        if (plain.length !in 15..34) return false
        val moved = plain.drop(4) + plain.take(4)
        var remainder = 0
        for (c in moved) {
            val digits = if (c.isDigit()) (c - '0').toString() else (c - 'A' + 10).toString()
            for (d in digits) remainder = (remainder * 10 + (d - '0')) % 97
        }
        return remainder == 1
    }
}
