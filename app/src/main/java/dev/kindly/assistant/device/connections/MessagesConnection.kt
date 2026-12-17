package dev.kindly.assistant.device.connections

import android.content.Intent
import android.net.Uri
import dev.kindly.assistant.core.Catalog

/** Text messages: opens one already written to the right person. Sending is still done on screen, where it asks. */
internal object MessagesConnection : PhoneConnection {
    override val info = Catalog.MESSAGES

    override fun offeredBy(phone: Phone, pkg: String) = phone.isA(pkg, Intent.CATEGORY_APP_MESSAGING)

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String {
        if (action != "compose") return "failed: there is no such action"
        val who = phone.who(args["to"])
        val number = who.number ?: return who.problem
        val words = args["text"]?.trim().orEmpty()
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number, "+")}")).putExtra("sms_body", words)
        return phone.handTo(app, intent, if (words.isEmpty()) "a new text to $number is open. Nothing is typed yet: type the message on screen, then tap Send"
            else "the text to $number is written and on screen. It is NOT sent yet: tap Send on the screen now to send it")
    }
}
