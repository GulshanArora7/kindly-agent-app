package dev.kindly.assistant.device.connections

import android.content.Intent
import android.net.Uri
import dev.kindly.assistant.core.Catalog

/** Routes and places, by handing the map app the place to go to. */
internal object MapsConnection : PhoneConnection {
    override val info = Catalog.MAPS

    override fun offeredBy(phone: Phone, pkg: String) = phone.isA(pkg, Intent.CATEGORY_APP_MAPS) || phone.views(pkg, "google.navigation:q=x")

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String = when (action) {
        "navigate" -> place(phone, args["to"], app, directions = true)
        "find" -> place(phone, args["what"], app, directions = false)
        else -> "failed: there is no such action"
    }

    private fun place(phone: Phone, what: String?, app: String, directions: Boolean): String {
        val where = what?.trim().orEmpty()
        if (where.isEmpty()) return "failed: say where"
        val onMap = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(where)}"))
        if (!directions) return phone.handTo(app, onMap, "\"$where\" is on the map")
        val opened = phone.handTo(app, Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(where)}")), "directions to $where are on screen")
        // Not every map app understands the directions form; the plain map search works in all of them.
        return if (opened.startsWith("failed")) phone.handTo(app, onMap, "\"$where\" is on the map; start directions from there") else opened
    }
}
