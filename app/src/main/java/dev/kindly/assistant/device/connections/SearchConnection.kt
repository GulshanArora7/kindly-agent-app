package dev.kindly.assistant.device.connections

import android.app.SearchManager
import android.content.Intent
import dev.kindly.assistant.core.Catalog

/**
 * Search inside an app: for any app that takes Android's standard search request (video, shopping
 * and store apps often do), this lands on its results in one step. What to tap in the results is
 * still decided on the screen.
 */
internal object SearchConnection : PhoneConnection {
    override val info = Catalog.SEARCH

    override fun offeredBy(phone: Phone, pkg: String) = phone.handles(pkg, Intent(Intent.ACTION_SEARCH))

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String {
        if (action != "find") return "failed: there is no such action"
        val wanted = args["query"]?.trim().orEmpty()
        if (wanted.isEmpty()) return "failed: say what to search for"
        // Apps read the words from one of these two places.
        val intent = Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, wanted).putExtra("query", wanted)
        return phone.handTo(app, intent, "the results for \"$wanted\" should be on screen. Look at the screen and tap the one that was asked for")
    }
}
