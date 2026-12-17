package dev.kindly.assistant.device

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import dev.kindly.assistant.core.AgentLoop
import dev.kindly.assistant.core.AgentState
import dev.kindly.assistant.core.Meter
import dev.kindly.assistant.core.Profile
import dev.kindly.assistant.core.ProfileEntry
import dev.kindly.assistant.core.ProfileSource
import dev.kindly.assistant.core.Routine
import dev.kindly.assistant.core.RunConfig
import dev.kindly.assistant.core.UserChannel
import dev.kindly.assistant.core.YesNo
import dev.kindly.assistant.device.connections.PhoneConnections
import dev.kindly.assistant.data.ActivityLog
import dev.kindly.assistant.data.Settings
import dev.kindly.assistant.llm.LlmFactory
import dev.kindly.assistant.llm.ModelPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The accessibility service, and the app's composition root: it builds the agent loop and plugs
 * the Android adapters (screen and gestures, overlay, voice) into the loop's ports. It holds no
 * decision logic of its own.
 */
class AssistantService : AccessibilityService(), UserChannel {
    private val scope: CoroutineScope = MainScope()
    private lateinit var settings: Settings
    private lateinit var voice: VoiceIO
    private lateinit var overlay: Overlay
    private lateinit var loop: AgentLoop
    private lateinit var device: AccessibilityDevice
    private var clearStatus: Job? = null
    private var followUp: Job? = null
    private lateinit var wake: WakeListener
    private lateinit var stopWord: StopListener

    /** A spoken "stop" is listened for during a task only where the owner already chose hands-free. */
    private fun canSayStop() = settings.wakeWord && voice.hasMicPermission()

    /** Routines that came due while the phone was locked or Kindly was busy, with when they came due. */
    private val waiting = ArrayDeque<Pair<Routine, Long>>()
    private var startingRoutine: Job? = null
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = startWaitingRoutine()
    }

    private fun screenOn(): Boolean = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive


    /** What hands-free last heard, for the Settings page. */
    val handsFreeStatus: StateFlow<String> get() = wake.status

    /** Starts or stops hands-free listening to match the setting. */
    fun refreshWake() {
        if (!::wake.isInitialized) return
        if (settings.wakeWord) wake.start() else wake.stop()
        if (::stopWord.isInitialized) { if (settings.wakeWord) stopWord.start() else stopWord.stop() }
    }

    /** A routine has come due. It starts now if it can; otherwise it waits for the phone to be unlocked and idle. */
    fun routineDue(routine: Routine) {
        waiting.addLast(routine to SystemClock.elapsedRealtime())
        startWaitingRoutine()
    }

    private fun startWaitingRoutine() {
        // A routine that could not start within two hours is dropped; it will come round again.
        while (waiting.isNotEmpty() && SystemClock.elapsedRealtime() - waiting.first().second > ROUTINE_PATIENCE_MS) waiting.removeFirst()
        if (waiting.isEmpty() || startingRoutine?.isActive == true) return
        if (loop.isRunning || voice.isListening || device.isLocked() || device.inCall()) return
        val routine = waiting.removeFirst().first
        startingRoutine = scope.launch {
            followUp?.cancel()
            if (routine.askFirst) {
                val agreed = withTimeoutOrNull(ROUTINE_ASK_MS) { confirm("It's time for your routine: ${routine.text}. Shall I start?") }
                if (agreed != true) {
                    flash("Skipped your routine.")
                    return@launch
                }
            } else {
                flash("Starting your routine: ${routine.text}")
                say("Starting your routine.")
                delay(4000)
            }
            if (!loop.isRunning && !device.isLocked()) loop.submit(routine.text)
        }
    }

    private var lastFinishedAt = 0L

    /** How many requests in a row came from listening after a task, with nobody calling Kindly in between. */
    private var followUps = 0
    private val heard = MutableStateFlow<String?>(null)

    /** What the assistant is doing right now. */
    val state: StateFlow<AgentState> get() = loop.state

    /** Non-null while listening: the words heard so far (empty until the first word). */
    val hearing: StateFlow<String?> = heard

    override fun onServiceConnected() {
        super.onServiceConnected()
        settings = Settings(this)
        // The orb over other apps wears the colours the owner chose.
        Look.current = settings.look
        ActivityLog.init(this)
        voice = VoiceIO(this, stt = { settings.sttConfig() }, lock = { settings.voiceLockConfig() })
        overlay = Overlay(this, onTalk = ::talk, onStop = ::stopAll, showButton = { settings.floatingButton }, canSayStop = ::canSayStop)
        device = AccessibilityDevice(this) { settings.policies() }
        loop = AgentLoop(
            scope = scope,
            device = device,
            user = this,
            config = { RunConfig(settings.policies(), settings.dryRun, settings.allowCalls, strictPrivacy = settings.strictPrivacy) },
            connections = PhoneConnections(this) { device.contacts(it) },
            clock = { PhoneConnections.now() },
            plannerFactory = { ModelPlanner(LlmFactory.create(settings)) },
            listener = ActivityLog,
            meter = Meter { settings.takeModelCall() },
            profile = object : ProfileSource {
                override fun profile(): Profile = settings.profile
                override fun add(entry: ProfileEntry) = settings.addProfileEntry(entry)
            },
        )
        overlay.show()
        scope.launch { loop.state.collect { render(it) } }
        stopWord = StopListener(
            context = this, scope = scope,
            // Never while Kindly is talking or waiting for a spoken answer: it would hear itself, or take the microphone.
            mayListen = {
                canSayStop() && loop.isRunning && !MicUse.reserved && !voice.isListening && !voice.isSpeaking &&
                    loop.state.value !is AgentState.AwaitingConfirmation && !device.inCall() && !device.isLocked()
            },
            onStop = {
                if (loop.isRunning) {
                    stopAll()
                    flash("Stopped, because you said stop.")
                }
            },
        )
        wake = WakeListener(
            context = this, scope = scope,
            mayListen = {
                settings.wakeWord && !MicUse.reserved && voice.hasMicPermission() && !loop.isRunning && !voice.isListening && !voice.isSpeaking &&
                    followUp?.isActive != true && startingRoutine?.isActive != true && !device.isLocked() && !device.inCall() && screenOn()
            },
            stt = { settings.sttConfig() }, lock = { settings.voiceLockConfig() },
            onName = {
                // Show at once that the name was heard, while the rest of the sentence is still being said.
                clearStatus?.cancel()
                heard.value = ""
                overlay.render(BubbleMode.LISTENING, "Yes? I'm listening…")
            },
            onCalled = { request ->
                if (request.isBlank()) {
                    // Only the name: listen for the request in the usual way.
                    if (!voice.isListening && !loop.isRunning) talk()
                } else if (!loop.isRunning) {
                    heard.value = null
                    voice.acknowledge()
                    overlay.render(BubbleMode.WORKING, "Heard: $request")
                    loop.submit(request, continuing = inConversation())
                }
            },
            onDropped = { reason ->
                if (!voice.isListening && !loop.isRunning) {
                    heard.value = null
                    // Never vanish without a word: say that it was not caught, so it is clear to try again.
                    flash(reason.ifBlank { "I didn't catch that. Please say it again." })
                }
            },
        )
        refreshWake()
        registerReceiver(unlocked, IntentFilter(Intent.ACTION_USER_PRESENT))
        RoutineScheduler.sync(this)
        connected.value = this
    }

    // The loop reads the screen itself; events are only used to tuck the floating button away
    // while Kindly's own screen is open.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!::overlay.isInitialized || !::device.isInitialized) return
        val front = device.frontPackage() ?: return
        overlay.setBubbleVisible(front != packageName)
    }

    override fun onInterrupt() {
        stopAll()
    }

    override fun onDestroy() {
        connected.value = null
        if (::wake.isInitialized) wake.stop()
        if (::stopWord.isInitialized) stopWord.stop()
        runCatching { unregisterReceiver(unlocked) }
        if (::loop.isInitialized) {
            loop.stop()
            overlay.remove()
            voice.release()
        }
        scope.cancel()
        super.onDestroy()
    }

    /** Applies a changed "floating button" setting straight away. */
    fun refreshControls() {
        if (::overlay.isInitialized) overlay.refresh()
    }

    /** Starts a typed request, from the app's own screen. */
    fun submit(text: String) {
        followUp?.cancel()
        followUps = 0
        voice.stopSpeaking()
        loop.submit(text, continuing = inConversation())
    }

    /** A request within a couple of minutes of the last one is treated as part of the same conversation. */
    private fun inConversation(): Boolean =
        lastFinishedAt != 0L && SystemClock.elapsedRealtime() - lastFinishedAt < CONVERSATION_WINDOW_MS

    /**
     * After a task ends, or when Kindly has asked something, listens for what comes next so there
     * is no need to open Kindly or tap anything. Silence ends the conversation quietly.
     */
    private fun listenForFollowUp(spoken: String) {
        followUp?.cancel()
        // During a call Kindly stays out of the way until the button is pressed again.
        if (!settings.conversation || !voice.hasMicPermission() || device.inCall()) return
        // Kindly listens on after a task only so many times in a row. After that it goes quiet until
        // it is called again, so sound in the room cannot keep it working by itself.
        if (followUps >= MAX_FOLLOW_UPS) {
            followUps = 0
            return
        }
        followUp = scope.launch {
            // Let the reply finish being read out first, or the microphone would hear Kindly itself.
            voice.awaitQuiet()
            if (loop.isRunning || voice.isListening || device.inCall()) return@launch
            clearStatus?.cancel()
            heard.value = ""
            overlay.render(BubbleMode.LISTENING, "Anything else? Say it, or stay quiet to finish.")
            // Only a voice close to the phone counts here, and the wait is short.
            val said = voice.listenOnce(near = true)
            heard.value = null
            when {
                said.isNullOrBlank() || DONE_WORDS.containsMatchIn(said) -> {
                    followUps = 0
                    overlay.render(BubbleMode.IDLE, null)
                }
                else -> {
                    followUps++
                    loop.submit(said, continuing = true)
                }
            }
        }
    }

    fun stopAll() {
        followUp?.cancel()
        lastFinishedAt = 0L
        heard.value = null
        voice.cancelListening()
        voice.stopSpeaking()
        loop.stop()
    }

    /** Called from the quick-settings tile: closes the shade, then listens. */
    fun talkFromShade() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        scope.launch {
            delay(350)
            talk()
        }
    }

    /** Starts listening for one spoken request; a second call while listening cancels it. */
    fun talk() {
        if (loop.isRunning) return
        followUp?.cancel()
        followUps = 0
        if (voice.isListening) {
            voice.cancelListening()
            heard.value = null
            overlay.render(BubbleMode.IDLE, null)
            return
        }
        if (!voice.hasMicPermission()) {
            flash("Open Kindly and allow the microphone first.")
            return
        }
        clearStatus?.cancel()
        overlay.render(BubbleMode.LISTENING, "Go ahead, I'm listening…")
        heard.value = ""
        voice.listen(
            onPartial = {
                heard.value = it
                overlay.render(BubbleMode.LISTENING, it)
            },
            onResult = {
                heard.value = null
                loop.submit(it, continuing = inConversation())
            },
            onFailure = {
                heard.value = null
                flash(it)
            },
        )
    }

    private fun render(state: AgentState) {
        clearStatus?.cancel()
        when (state) {
            AgentState.Idle -> overlay.render(BubbleMode.IDLE, null)
            AgentState.Thinking -> overlay.render(BubbleMode.WORKING, "Thinking about the next step…")
            is AgentState.Acting -> overlay.render(BubbleMode.WORKING, state.what.replaceFirstChar { it.uppercase() })
            is AgentState.AwaitingConfirmation -> overlay.render(BubbleMode.WORKING, "Waiting for your OK below")
            is AgentState.Finished -> {
                startWaitingRoutine()
                lastFinishedAt = SystemClock.elapsedRealtime()
                flash(state.message)
                listenForFollowUp(state.message)
            }
        }
    }

    private fun flash(message: String) {
        clearStatus?.cancel()
        overlay.render(BubbleMode.MESSAGE, message)
        clearStatus = scope.launch {
            delay(7000)
            overlay.render(BubbleMode.IDLE, null)
        }
    }

    // ---- UserChannel ----

    /**
     * Asks before a sensitive step. The answer can be tapped or, if that is switched on, spoken:
     * whichever comes first wins and the other is called off.
     */
    override suspend fun confirm(question: String): Boolean = coroutineScope {
        val byVoice = settings.voiceConfirm && voice.hasMicPermission()
        if (settings.speakReplies) voice.speak(question)
        val tapped = async { overlay.confirm(question, byVoice, longYes = settings.voiceLockConfig() != null) }
        val spoken = if (byVoice) async { hearYesNo(question) } else null
        val answer = select<Boolean> {
            tapped.onAwait { it }
            spoken?.onAwait { it }
        }
        tapped.cancel()
        spoken?.cancel()
        voice.cancelListening()
        answer
    }

    /** Listens until it hears a clear yes or no. Anything unclear is ignored, never taken as a yes. */
    private suspend fun hearYesNo(question: String): Boolean {
        // Wait for the question to finish being read out, or the microphone would hear Kindly itself.
        voice.awaitQuiet()
        // Keeps listening for as long as the prompt is on screen; tapping a button ends this.
        while (true) {
            val heard = voice.listenForAnswer()
            val said = heard?.words.orEmpty()
            if (heard?.voiceMismatch == true) {
                overlay.showHeard(said, mismatch = true)
                delay(400)
                continue
            }
            when (YesNo.parse(said)) {
                // A no is taken from anyone but a voice that is clearly somebody else's (those never get this far).
                false -> return false
                true -> if (heard?.ownerConfirmed == true) return true else overlay.showHeard(said, needLonger = true)
                null -> overlay.showHeard(said)
            }
            delay(400)
        }
        @Suppress("UNREACHABLE_CODE")
        awaitCancellation()
    }

    override fun say(message: String) {
        // Never talk over the owner's call.
        if (settings.speakReplies && !device.inCall()) voice.speak(message)
    }

    companion object {
        private const val CONVERSATION_WINDOW_MS = 2 * 60 * 1000L
        private const val MAX_FOLLOW_UPS = 2
        private const val ROUTINE_PATIENCE_MS = 2 * 60 * 60 * 1000L
        private const val ROUTINE_ASK_MS = 2 * 60 * 1000L
        private val DONE_WORDS = Regex(
            "^(no|nope|nothing|no thanks|no thank you|that'?s all|that is all|stop|done|bas|nahi|kuch nahi)[.!]?$",
            RegexOption.IGNORE_CASE,
        )
        private val connected = MutableStateFlow<AssistantService?>(null)

        /** The running service, or null while it is switched off in Accessibility settings. */
        val instance: StateFlow<AssistantService?> = connected
    }
}
