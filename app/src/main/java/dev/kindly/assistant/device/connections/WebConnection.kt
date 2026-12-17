package dev.kindly.assistant.device.connections

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import dev.kindly.assistant.core.Catalog

/** The browser: opening a page or running a search in one step. Only encrypted (https) pages. */
internal object WebConnection : PhoneConnection {
    override val info = Catalog.WEB

    override fun offeredBy(phone: Phone, pkg: String) = phone.isA(pkg, Intent.CATEGORY_APP_BROWSER)

    override fun run(phone: Phone, action: String, args: Map<String, String>, app: String): String = when (action) {
        "open" -> open(phone, args["url"], app)
        "search" -> search(phone, args["query"], app)
        else -> "failed: there is no such action"
    }

    private fun open(phone: Phone, url: String?, app: String): String {
        val wanted = url?.trim().orEmpty()
        if (wanted.isEmpty()) return "failed: say what to open"
        if (wanted.any { it.isWhitespace() }) return "failed: that is not a web address. Use the search action for words."
        // Anything that names another kind of link (javascript:, file:, intent:, tel: and so on) is refused outright.
        if (OTHER_SCHEME.containsMatchIn(wanted) && !wanted.startsWith("https://", ignoreCase = true)) return "failed: only https pages can be opened this way"
        val address = if (wanted.startsWith("http://", ignoreCase = true) || wanted.startsWith("https://", ignoreCase = true)) wanted else "https://$wanted"
        if (!address.startsWith("https://", ignoreCase = true)) return "failed: only https pages can be opened this way"
        val host = Uri.parse(address).host.orEmpty()
        if (!HOST.matches(host)) return "failed: that is not a web address"
        return phone.handTo(app, Intent(Intent.ACTION_VIEW, Uri.parse(address)), "opened $address")
    }

    private val OTHER_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:(?!\\d)")
    private val HOST = Regex("[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")

    private fun search(phone: Phone, query: String?, app: String): String {
        val wanted = query?.trim().orEmpty()
        if (wanted.isEmpty()) return "failed: say what to search for"
        val done = "searched the web for \"$wanted\""
        val asked = phone.handTo(app, Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, wanted), done)
        // Browsers that do not take a search request directly still open a search page.
        return if (asked.startsWith("failed")) phone.handTo(app, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(wanted)}")), done) else asked
    }
}
