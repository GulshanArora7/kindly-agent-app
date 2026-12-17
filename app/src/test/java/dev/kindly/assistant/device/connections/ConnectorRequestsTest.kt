package dev.kindly.assistant.device.connections

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import dev.kindly.assistant.core.Contact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What each connector actually hands to an app, and how it behaves on awkward input. These run
 * without a phone: the request is caught at the moment it would be sent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConnectorRequestsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    private inner class Catching(val accepts: Boolean = true, val permitted: Boolean = true) : Phone(
        app,
        { name ->
            listOf(Contact("Sam", "+911234567890"), Contact("Sam Office", "+911111111111"), Contact("Mum", "98765 43210"), Contact("Ravi K", "+912"), Contact("Ravi S", "+913"))
                .filter { it.name.contains(name, ignoreCase = true) }
        },
    ) {
        val sent = ArrayList<Intent>()
        override fun may(permission: String) = permitted
        override fun send(intent: Intent): Boolean {
            sent += intent
            return accepts
        }
    }

    private fun run(connection: PhoneConnection, action: String, args: Map<String, String>, phone: Catching = Catching(), pkg: String = "the.app") =
        Triple(connection.run(phone, action, args, pkg), phone.sent.lastOrNull(), phone)

    @Test
    fun `whatsapp opens the exact contact's chat with the message, in the allowed app only`() {
        val (result, intent) = run(WhatsAppConnection, "chat", mapOf("to" to "Sam", "text" to "On my way & hungry"))
        assertTrue(result, result.startsWith("ok") && result.contains("NOT sent"))
        assertEquals("https://wa.me/911234567890?text=On%20my%20way%20%26%20hungry", intent!!.dataString)
        assertEquals("the.app", intent.`package`)
    }

    @Test
    fun `whatsapp with a number that has no country code opens the chat and says the message is not typed`() {
        val (result, intent) = run(WhatsAppConnection, "chat", mapOf("to" to "Mum", "text" to "Hello"))
        assertTrue(result, result.contains("not typed yet"))
        assertEquals("smsto:9876543210", intent!!.dataString)
    }

    @Test
    fun `an unclear or unknown person is never guessed at, and nothing is opened`() {
        val several = run(WhatsAppConnection, "chat", mapOf("to" to "Ravi"))
        assertTrue(several.first, several.first.contains("several contacts match") && several.second == null)
        val nobody = run(MessagesConnection, "compose", mapOf("to" to "Zed", "text" to "hi"))
        assertTrue(nobody.first, nobody.first.contains("nobody called") && nobody.second == null)
        val blank = run(MessagesConnection, "compose", mapOf("text" to "hi"))
        assertTrue(blank.first.startsWith("failed") && blank.second == null)
        val noPermission = run(MessagesConnection, "compose", mapOf("to" to "Sam", "text" to "hi"), Catching(permitted = false))
        assertTrue(noPermission.first, noPermission.first.contains("contacts permission") && noPermission.second == null)
    }

    @Test
    fun `a typed number is used as it is, without needing the contacts`() {
        val (result, intent) = run(MessagesConnection, "compose", mapOf("to" to "+91 12345 67890", "text" to "Hi there"), Catching(permitted = false))
        assertTrue(result, result.startsWith("ok"))
        assertEquals("smsto:+911234567890", intent!!.dataString)
        assertEquals("Hi there", intent.getStringExtra("sms_body"))
        assertEquals(Intent.ACTION_SENDTO, intent.action)
    }

    @Test
    fun `email carries the address, subject and text, and refuses a name in place of an address`() {
        val (result, intent) = run(EmailConnection, "compose", mapOf("to" to "sam@example.com", "subject" to "Running late", "body" to "Ten minutes & sorry"))
        assertTrue(result, result.contains("NOT sent"))
        assertEquals("mailto:sam@example.com?subject=Running%20late&body=Ten%20minutes%20%26%20sorry", intent!!.dataString)
        assertEquals("Running late", intent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertTrue(run(EmailConnection, "compose", mapOf("to" to "Sam")).first.startsWith("failed"))
        assertTrue(run(EmailConnection, "compose", emptyMap()).first.startsWith("failed"))
        // No address is fine: the draft opens and the person is chosen on screen.
        assertEquals("mailto:?body=Hello", run(EmailConnection, "compose", mapOf("body" to "Hello")).second!!.dataString)
    }

    @Test
    fun `maps starts directions, and falls back to showing the place when the app does not take directions`() {
        val (result, intent) = run(MapsConnection, "navigate", mapOf("to" to "Pune Airport, Terminal 1"))
        assertTrue(result.startsWith("ok"))
        assertEquals("google.navigation:q=Pune%20Airport%2C%20Terminal%201", intent!!.dataString)
        assertEquals("geo:0,0?q=petrol%20station%20near%20me", run(MapsConnection, "find", mapOf("what" to "petrol station near me")).second!!.dataString)
        assertTrue(run(MapsConnection, "navigate", mapOf("to" to "  ")).first.startsWith("failed"))
        val refusing = Catching(accepts = false)
        val fallback = MapsConnection.run(refusing, "navigate", mapOf("to" to "Pune"), "the.app")
        assertTrue(fallback.startsWith("failed"))
        assertEquals(listOf("google.navigation:q=Pune", "geo:0,0?q=Pune"), refusing.sent.map { it.dataString })
    }

    @Test
    fun `the browser opens only real https addresses and sends words to search`() {
        assertEquals("https://example.com/a?b=c", run(WebConnection, "open", mapOf("url" to "example.com/a?b=c")).second!!.dataString)
        assertTrue(run(WebConnection, "open", mapOf("url" to "http://example.com")).first.contains("only https"))
        assertTrue(run(WebConnection, "open", mapOf("url" to "train times to Pune")).first.contains("not a web address"))
        assertTrue(run(WebConnection, "open", mapOf("url" to "javascript:alert(1)")).first.startsWith("failed"))
        assertTrue(run(WebConnection, "open", mapOf("url" to "")).first.startsWith("failed"))
        val (result, intent) = run(WebConnection, "search", mapOf("query" to "train times to Pune"))
        assertTrue(result.startsWith("ok"))
        assertEquals(Intent.ACTION_WEB_SEARCH, intent!!.action)
        assertEquals("train times to Pune", intent.getStringExtra(android.app.SearchManager.QUERY))
    }

    @Test
    fun `music asks the player by name and refuses an empty request`() {
        val (result, intent) = run(MusicConnection, "play", mapOf("what" to "some jazz"))
        assertTrue(result.startsWith("ok"))
        assertEquals(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH, intent!!.action)
        assertEquals("some jazz", intent.getStringExtra(android.app.SearchManager.QUERY))
        assertEquals("the.app", intent.`package`)
        assertTrue(run(MusicConnection, "play", emptyMap()).first.startsWith("failed"))
    }

    @Test
    fun `the clock gets the right hour and minute, in the allowed clock app, and refuses nonsense`() {
        val (result, intent) = run(ClockConnection, "set_alarm", mapOf("time" to "7:30 pm", "label" to "Medicine"))
        assertEquals("ok, alarm set for 19:30", result)
        assertEquals(19, intent!!.getIntExtra(android.provider.AlarmClock.EXTRA_HOUR, -1))
        assertEquals(30, intent.getIntExtra(android.provider.AlarmClock.EXTRA_MINUTES, -1))
        assertEquals("Medicine", intent.getStringExtra(android.provider.AlarmClock.EXTRA_MESSAGE))
        assertEquals("the.app", intent.`package`)
        assertTrue(run(ClockConnection, "set_alarm", mapOf("time" to "soon")).first.startsWith("failed"))
        val timer = run(ClockConnection, "set_timer", mapOf("minutes" to "1.5"))
        assertEquals(90, timer.second!!.getIntExtra(android.provider.AlarmClock.EXTRA_LENGTH, -1))
        assertTrue(run(ClockConnection, "set_timer", mapOf("minutes" to "0")).first.startsWith("failed"))
        assertTrue(run(ClockConnection, "set_timer", mapOf("minutes" to "100000")).first.startsWith("failed"))
    }

    @Test
    fun `contacts answer with what was found, and say so plainly when there is nothing`() {
        assertEquals("ok, Mum: 98765 43210", run(ContactsConnection, "find", mapOf("name" to "Mum")).first)
        assertTrue(run(ContactsConnection, "find", mapOf("name" to "Zed")).first.contains("nobody called"))
        assertTrue(run(ContactsConnection, "find", mapOf("name" to "Mum"), Catching(permitted = false)).first.contains("contacts permission"))
    }

    @Test
    fun `when the app refuses the request the planner is told to use the screen, and unknown actions fail cleanly`() {
        val refused = run(EmailConnection, "compose", mapOf("body" to "Hello"), Catching(accepts = false))
        assertTrue(refused.first, refused.first.contains("on the app's screen instead"))
        for (connection in listOf(CalendarConnection, ClockConnection, MapsConnection, MusicConnection, ContactsConnection, WebConnection, EmailConnection, MessagesConnection, WhatsAppConnection)) {
            assertTrue(connection.info.id, connection.run(Catching(), "no_such_action", emptyMap(), "the.app").startsWith("failed"))
            // With no allowed app to hand the job to, nothing is sent anywhere.
            connection.info.actions.filter { it.opens }.forEach { action ->
                val phone = Catching()
                val result = connection.run(phone, action.name, mapOf("to" to "+911234567890", "what" to "x", "url" to "example.com", "query" to "x", "body" to "x", "text" to "x"), "")
                assertTrue("${connection.info.id}.${action.name}: $result", result.startsWith("failed") && phone.sent.isEmpty())
            }
        }
    }
}
