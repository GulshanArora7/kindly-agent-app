package dev.kindly.assistant.device.connections

import android.content.Intent
import android.net.Uri
import dev.kindly.assistant.core.Catalog

/** Email: opens a new message already filled in. Sending is still done on screen, where it asks. */
internal object EmailConnection : PhoneConnection {
    override val info = Catalog.EMAIL

    override fun offeredBy(phone: Phone, pkg: String) = phone.isA(pkg, Intent.CATEGORY_APP_EMAIL)

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String {
        if (action != "compose") return "failed: there is no such action"
        val to = args["to"]?.trim().orEmpty()
        if (to.isNotEmpty() && !to.contains('@')) return "failed: \"to\" must be an email address. Leave it out and choose the person on screen instead."
        val subject = args["subject"]?.trim().orEmpty()
        val body = args["body"]?.trim().orEmpty()
        if (to.isEmpty() && subject.isEmpty() && body.isEmpty()) return "failed: say who it is for or what it should say"
        // Both ways of passing the words are used, because mail apps differ in which one they read.
        val query = listOfNotNull(
            subject.takeIf { it.isNotEmpty() }?.let { "subject=${Uri.encode(it)}" },
            body.takeIf { it.isNotEmpty() }?.let { "body=${Uri.encode(it)}" },
        ).joinToString("&")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(to, "@")}" + if (query.isEmpty()) "" else "?$query"))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
        if (to.isNotEmpty()) intent.putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
        return phone.handTo(app, intent, "the email is written and on screen. It is NOT sent yet: check the recipient, then tap Send on the screen to send it")
    }
}
