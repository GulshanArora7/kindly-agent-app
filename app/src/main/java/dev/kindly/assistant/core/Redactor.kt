package dev.kindly.assistant.core

/**
 * Masks the most damaging things a screen can show before the screen is planned on, logged or
 * sent to a model: payment card numbers and one-time codes. It is a safety net, not a guarantee;
 * the allowed list is what keeps private apps away from the model in the first place.
 */
object Redactor {
    private val CARD = Regex("(?<!\\d)\\d(?:[ -]?\\d){12,18}(?!\\d)")
    private val CODE_CONTEXT = Regex(
        "\\b(otp|code|pin|passcode|verification|one[- ]time|cvv|cvc)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val CODE = Regex("(?<!\\d)\\d{3,8}(?!\\d)")

    fun text(value: String): String {
        if (value.none { it.isDigit() }) return value
        var out = CARD.replace(value) { match ->
            if (luhn(match.value.filter { it.isDigit() })) "[card number hidden]" else match.value
        }
        // Short numbers are only codes when the text around them says so ("Your OTP is 482913").
        if (CODE_CONTEXT.containsMatchIn(out)) out = CODE.replace(out, "[code hidden]")
        return out
    }

    fun screen(screen: Screen): Screen {
        val masked = screen.elements.map { element ->
            val text = text(element.text)
            if (text == element.text) element else element.copy(text = text)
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
}
