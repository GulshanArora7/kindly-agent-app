package dev.kindly.assistant.device.connections

import android.Manifest
import android.content.Intent
import dev.kindly.assistant.core.Catalog

/** Looking a number up in the phone's contacts. */
internal object ContactsConnection : PhoneConnection {
    override val info = Catalog.CONTACTS

    override fun offeredBy(phone: Phone, pkg: String) = phone.isA(pkg, Intent.CATEGORY_APP_CONTACTS)

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String {
        if (action != "find") return "failed: there is no such action"
        val wanted = args["name"]?.trim().orEmpty()
        if (wanted.isEmpty()) return "failed: say whose number"
        if (!phone.may(Manifest.permission.READ_CONTACTS)) return Phone.NO_CONTACTS
        val found = phone.contacts(wanted)
        return if (found.isEmpty()) "ok, nobody called \"$wanted\" is in the contacts" else "ok, " + found.joinToString("; ") { "${it.name}: ${it.number}" }
    }
}
