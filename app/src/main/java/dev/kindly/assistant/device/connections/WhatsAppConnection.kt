package dev.kindly.assistant.device.connections

import android.content.Intent
import android.net.Uri
import dev.kindly.assistant.core.Catalog

/**
 * WhatsApp and WhatsApp Business: jumps straight to someone's chat, with the message written when
 * possible. Sending is still done on screen, where it asks.
 */
internal object WhatsAppConnection : PhoneConnection {
    override val info = Catalog.WHATSAPP

    // Recognised by name, because these apps declare no category of their own.
    private val PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")

    override fun offeredBy(phone: Phone, pkg: String) = pkg in PACKAGES

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String {
        if (action != "chat") return "failed: there is no such action"
        val who = phone.who(args["to"])
        val number = who.number ?: return who.problem
        val words = args["text"]?.trim().orEmpty()
        // A number with its country code can carry the message with it; one without can only open the chat.
        if (number.startsWith("+")) {
            val link = "https://wa.me/${number.filter { it.isDigit() }}" + if (words.isEmpty()) "" else "?text=${Uri.encode(words)}"
            val done = if (words.isEmpty()) "the chat is open" else "the chat is open with the message already typed. It is NOT sent yet: tap the Send button on the screen now to send it"
            val opened = phone.handTo(app, Intent(Intent.ACTION_VIEW, Uri.parse(link)), done)
            if (opened.startsWith("ok")) return opened
        }
        return phone.handTo(app, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number, "+")}")), "the chat is open" + if (words.isEmpty()) "" else ". The message is not typed yet: type it into the message box on screen, then tap Send")
    }
}
