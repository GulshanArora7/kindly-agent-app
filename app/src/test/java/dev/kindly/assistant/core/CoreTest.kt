package dev.kindly.assistant.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val chat = AppPolicy(pkg = "com.chat", label = "Chat", canRead = true, canTap = true, canType = true)
private val readOnly = AppPolicy(pkg = "com.news", label = "News", canRead = true, canTap = false, canType = false)
private val locked = chat.copy(pkg = "com.bank", label = "Bank", blockSensitive = true)
private val policies = listOf(chat, readOnly, locked)

private fun screen(pkg: String, vararg elements: UiElement) = Screen(pkg, elements.toList())
private fun button(index: Int, text: String) = UiElement(index, "Button", text, clickable = true)
private fun field(index: Int, hint: String = "", password: Boolean = false, focused: Boolean = false) =
    UiElement(index, "EditText", "", hint = hint, editable = true, password = password, focused = focused)

class SafetyGateTest {
    @Test
    fun `an app that is not on the list is refused`() {
        val verdict = SafetyGate.check(Command.Tap(0), screen("com.other", button(0, "OK")), policies)
        assertTrue(verdict is Verdict.Deny)
    }

    @Test
    fun `an ordinary tap in an allowed app runs`() {
        assertEquals(Verdict.Allow, SafetyGate.check(Command.Tap(0), screen("com.chat", button(0, "Search")), policies))
    }

    @Test
    fun `tapping is refused where only reading is allowed`() {
        assertTrue(SafetyGate.check(Command.Tap(0), screen("com.news", button(0, "Next")), policies) is Verdict.Deny)
        assertTrue(SafetyGate.check(Command.Scroll(Direction.DOWN), screen("com.news"), policies) is Verdict.Deny)
    }

    @Test
    fun `a send button asks first even when the planner did not flag it`() {
        val verdict = SafetyGate.check(Command.Tap(0), screen("com.chat", button(0, "Send")), policies)
        assertTrue(verdict is Verdict.Confirm)
    }

    @Test
    fun `a step the planner flags as risky asks first`() {
        val verdict = SafetyGate.check(Command.Tap(0, risky = true), screen("com.chat", button(0, "➤")), policies)
        assertTrue(verdict is Verdict.Confirm)
    }

    @Test
    fun `sensitive steps are refused where they are blocked`() {
        val verdict = SafetyGate.check(Command.Tap(0), screen("com.bank", button(0, "Pay now")), policies)
        assertTrue(verdict is Verdict.Deny)
    }

    @Test
    fun `password fields are never typed into`() {
        val verdict = SafetyGate.check(Command.Type(0, "secret"), screen("com.chat", field(0, password = true)), policies)
        assertTrue(verdict is Verdict.Deny)
    }

    @Test
    fun `enter in a message box asks first, enter in a search box does not`() {
        val message = screen("com.chat", field(0, hint = "Message", focused = true))
        val search = screen("com.chat", field(0, hint = "Search", focused = true))
        assertTrue(SafetyGate.check(Command.PressEnter(), message, policies) is Verdict.Confirm)
        assertEquals(Verdict.Allow, SafetyGate.check(Command.PressEnter(), search, policies))
    }

    @Test
    fun `only allowed apps can be opened`() {
        assertEquals(Verdict.Allow, SafetyGate.check(Command.OpenApp("chat"), screen(""), policies))
        assertTrue(SafetyGate.check(Command.OpenApp("Gallery"), screen(""), policies) is Verdict.Deny)
    }

    @Test
    fun `a missing item is refused`() {
        assertTrue(SafetyGate.check(Command.Tap(7), screen("com.chat", button(0, "OK")), policies) is Verdict.Deny)
    }
}

class CommandParserTest {
    @Test
    fun `reads a tap`() {
        assertEquals(Command.Tap(3), CommandParser.parse("""{"action":"tap","target":3}"""))
    }

    @Test
    fun `reads a risky type with text around the json`() {
        val reply = "Here you go:\n```json\n{\"action\":\"type\",\"target\":1,\"text\":\"hi\",\"risky\":true}\n```"
        assertEquals(Command.Type(1, "hi", risky = true), CommandParser.parse(reply))
    }

    @Test
    fun `reads scroll, done and ask`() {
        assertEquals(Command.Scroll(Direction.DOWN), CommandParser.parse("""{"action":"scroll","direction":"down"}"""))
        assertEquals(Command.Done("All set."), CommandParser.parse("""{"action":"done","say":"All set."}"""))
        assertEquals(Command.AskUser("Which one?"), CommandParser.parse("""{"action":"ask_user","say":"Which one?"}"""))
    }

    @Test
    fun `rejects replies that are not a usable action`() {
        assertNull(CommandParser.parse("I will tap the button."))
        assertNull(CommandParser.parse("""{"action":"tap"}"""))
        assertNull(CommandParser.parse("""{"action":"fly"}"""))
        assertNull(CommandParser.parse("""{"action":"tap","target":"""))
    }
}

class InstantCommandsTest {
    @Test
    fun `simple requests need no model`() {
        assertEquals(Command.Back, InstantCommands.match("Go back.", policies))
        assertEquals(Command.Home, InstantCommands.match("go home", policies))
        assertEquals(Command.Scroll(Direction.UP), InstantCommands.match("please scroll up", policies))
        assertEquals(Command.OpenApp("com.chat"), InstantCommands.match("Open Chat", policies))
    }

    @Test
    fun `anything else is left for the model`() {
        assertNull(InstantCommands.match("open Gallery", policies))
        assertNull(InstantCommands.match("send mum a message", policies))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AgentLoopTest {
    private class FakeDevice(var current: Screen) : Device {
        val executed = mutableListOf<Command>()
        override fun observe() = current
        override suspend fun execute(command: Command, screen: Screen): String {
            executed += command
            return "ok"
        }
    }

    private class FakeUser(private val answer: Boolean) : UserChannel {
        val said = mutableListOf<String>()
        val asked = mutableListOf<String>()
        override suspend fun confirm(question: String): Boolean {
            asked += question
            return answer
        }

        override fun say(message: String) {
            said += message
        }
    }

    private fun script(vararg commands: Command): Planner {
        val queue = ArrayDeque(commands.toList())
        return Planner { Plan.Next(queue.removeFirstOrNull() ?: Command.Done("Done.")) }
    }

    @Test
    fun `runs the planned steps and reports the result`() = runTest {
        val device = FakeDevice(screen("com.chat", button(0, "Search")))
        val user = FakeUser(answer = true)
        val loop = AgentLoop(this, device, user, { RunConfig(policies, dryRun = false) }, { script(Command.Tap(0), Command.Done("Found it.")) })

        loop.submit("find the search")
        advanceUntilIdle()

        assertEquals(listOf<Command>(Command.Tap(0)), device.executed)
        assertEquals(listOf("Found it."), user.said)
        assertEquals(AgentState.Finished("Found it."), loop.state.value)
    }

    @Test
    fun `a dry run touches nothing`() = runTest {
        val device = FakeDevice(screen("com.chat", button(0, "Search")))
        val user = FakeUser(answer = true)
        val loop = AgentLoop(this, device, user, { RunConfig(policies, dryRun = true) }, { script(Command.Tap(0)) })

        loop.submit("find the search")
        advanceUntilIdle()

        assertTrue(device.executed.isEmpty())
        assertTrue(user.said.single().startsWith("Dry run"))
    }

    @Test
    fun `a declined confirmation stops the run before anything is sent`() = runTest {
        val device = FakeDevice(screen("com.chat", button(0, "Send")))
        val user = FakeUser(answer = false)
        val loop = AgentLoop(this, device, user, { RunConfig(policies, dryRun = false) }, { script(Command.Tap(0)) })

        loop.submit("send it")
        advanceUntilIdle()

        assertEquals(1, user.asked.size)
        assertTrue(device.executed.isEmpty())
    }

    @Test
    fun `a screen that may not be read is hidden from the planner`() = runTest {
        val device = FakeDevice(screen("com.other", button(0, "Private")))
        var seen: PlanRequest? = null
        val planner = Planner { request ->
            seen = request
            Plan.Next(Command.Done("Done."))
        }
        val loop = AgentLoop(this, device, FakeUser(true), { RunConfig(policies, dryRun = false) }, { planner })

        loop.submit("what is on screen")
        advanceUntilIdle()

        assertNull(seen!!.screen)
    }

    @Test
    fun `refused steps end the run instead of looping`() = runTest {
        val device = FakeDevice(screen("com.other", button(0, "OK")))
        val user = FakeUser(answer = true)
        val planner = Planner { Plan.Next(Command.Tap(0)) }
        val loop = AgentLoop(this, device, user, { RunConfig(policies, dryRun = false) }, { planner })

        loop.submit("tap ok")
        advanceUntilIdle()

        assertTrue(device.executed.isEmpty())
        assertTrue(user.said.single().startsWith("I stopped"))
    }

    @Test
    fun `nothing runs with an empty allowed list`() = runTest {
        val device = FakeDevice(screen("com.chat", button(0, "OK")))
        val user = FakeUser(answer = true)
        val loop = AgentLoop(this, device, user, { RunConfig(emptyList(), dryRun = false) }, { script(Command.Tap(0)) })

        loop.submit("tap ok")
        advanceUntilIdle()

        assertTrue(device.executed.isEmpty())
    }
}

class SpeechGateStartTest {
    private fun frame(level: Int) = ShortArray(320) { if (it % 2 == 0) level.toShort() else (-level).toShort() }

    @Test
    fun `a start tone in the first moments does not hide a quiet answer`() {
        val gate = SpeechGate()
        repeat(6) { gate.feed(frame(4000)) }   // the tone, while the background level is being measured
        repeat(10) { gate.feed(frame(30)) }    // the room
        repeat(15) { gate.feed(frame(1500)) }  // "yes"
        assertEquals(SpeechGate.State.SPEAKING, gate.state)
        repeat(50) { gate.feed(frame(30)) }
        assertEquals(SpeechGate.State.FINISHED, gate.state)
    }

    @Test
    fun `a steady noisy room is still not taken for speech`() {
        val gate = SpeechGate()
        repeat(100) { gate.feed(frame(600)) }
        assertEquals(SpeechGate.State.WAITING, gate.state)
    }
}

/** Phones record at very different loudness. The same words must be heard on a quiet microphone. */
class QuietMicrophoneTest {
    private fun frame(level: Int) = ShortArray(320) { if (it % 2 == 0) level.toShort() else (-level).toShort() }

    @Test
    fun `a normal voice on a phone that records quietly is heard, for a request and for an answer`() {
        for (gate in listOf(SpeechGate(), SpeechGate.forAnswer())) {
            repeat(20) { gate.feed(frame(15)) }   // a silent room on a low-gain microphone
            repeat(25) { gate.feed(frame(260)) }  // speech, a sixth as loud as on another phone
            assertEquals(SpeechGate.State.SPEAKING, gate.state)
            repeat(60) { gate.feed(frame(15)) }
            assertEquals(SpeechGate.State.FINISHED, gate.state)
        }
    }

    @Test
    fun `soft syllables in the middle of a sentence do not end the recording`() {
        val gate = SpeechGate()
        repeat(20) { gate.feed(frame(20)) }
        repeat(20) { gate.feed(frame(900)) }   // "call my"
        repeat(30) { gate.feed(frame(90)) }    // a soft stretch, 0.6 s
        repeat(20) { gate.feed(frame(900)) }   // "wife on WhatsApp"
        assertEquals(SpeechGate.State.SPEAKING, gate.state)
        assertTrue(gate.lastSpeechMillis > 1500)
    }

    @Test
    fun `a single click is not speech`() {
        val gate = SpeechGate()
        repeat(20) { gate.feed(frame(20)) }
        gate.feed(frame(5000))
        repeat(20) { gate.feed(frame(20)) }
        assertEquals(SpeechGate.State.WAITING, gate.state)
    }
}

class AnswerGateTest {
    private fun frame(level: Int) = ShortArray(320) { if (it % 2 == 0) level.toShort() else (-level).toShort() }

    @Test
    fun `a sound barely above the room does not start an answer, a voice does`() {
        val far = SpeechGate.forAnswer()
        repeat(20) { far.feed(frame(40)) }
        repeat(30) { far.feed(frame(100)) }
        assertEquals(SpeechGate.State.WAITING, far.state)

        val near = SpeechGate.forAnswer()
        repeat(20) { near.feed(frame(40)) }
        repeat(20) { near.feed(frame(3000)) }
        repeat(40) { near.feed(frame(40)) }
        assertEquals(SpeechGate.State.FINISHED, near.state)
        assertTrue(!near.ranLong)
    }

    @Test
    fun `someone who keeps talking is marked as more than an answer`() {
        val gate = SpeechGate.forAnswer()
        repeat(20) { gate.feed(frame(40)) }
        repeat(300) { gate.feed(frame(3000)) }
        assertEquals(SpeechGate.State.FINISHED, gate.state)
        assertTrue(gate.ranLong)
    }
}
