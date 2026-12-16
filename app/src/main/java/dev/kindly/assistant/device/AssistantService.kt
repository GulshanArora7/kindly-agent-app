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
import dev.kindly.assistant.data.ActivityLog
import dev.kindly.assistant.data.Settings
import dev.kindly.assistant.llm.LlmFactory
import dev.kindly.assistant.llm.ModelPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

    /** Routines that came due while the phone was locked or Kindly was busy, with when they came due. */
    private val waiting = ArrayDeque<Pair<Routine, Long>>()
    private var startingRoutine: Job? = null
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = startWaitingRoutine()
    }

    private fun screenOn(): Boolean = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    /** Loads the on-phone speech model in the background when it will be needed, so the first request is quick. */
    fun warmSpeech() {
        if (settings.sttEngine != SttEngine.LOCAL) return
        scope.launch(Dispatchers.IO) { WhisperModels.warm(this@AssistantService, settings.sttLocalSize) }
    }

    /** What hands-free last heard, for the Settings page. */
    val handsFreeStatus: StateFlow<String> get() = wake.status

    /** Starts or stops hands-free listening to match the setting. */
    fun refreshWake() {
        if (!::wake.isInitialized) return
        if (settings.wakeWord) wake.start() else wake.stop()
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
    private val heard = MutableStateFlow<String?>(null)

    /** What the assistant is doing right now. */
    val state: StateFlow<AgentState> get() = loop.state

    /** Non-null while listening: the words heard so far (empty until the first word). */
    val hearing: StateFlow<String?> = heard

    override fun onServiceConnected() {
        super.onServiceConnected()
        settings = Settings(this)
        ActivityLog.init(this)
        voice = VoiceIO(this, stt = { settings.sttConfig() }, lock = { settings.voiceLockConfig() })
        overlay = Overlay(this, onTalk = ::talk, onStop = ::stopAll, showButton = { settings.floatingButton })
        device = AccessibilityDevice(this) { settings.policies() }
        loop = AgentLoop(
            scope = scope,
            device = device,
            user = this,
            config = { RunConfig(settings.policies(), settings.dryRun, settings.allowCalls) },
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
        wake = WakeListener(
            context = this, scope = scope,
            mayListen = {
                settings.wakeWord && voice.hasMicPermission() && !loop.isRunning && !voice.isListening && !voice.isSpeaking &&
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
                    if (reason.isBlank()) overlay.render(BubbleMode.IDLE, null) else flash(reason)
                }
            },
        )
        refreshWake()
        warmSpeech()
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
        followUp = scope.launch {
            // Let the reply finish being read out first, or the microphone would hear Kindly itself.
            voice.awaitQuiet()
            if (loop.isRunning || voice.isListening || device.inCall()) return@launch
            clearStatus?.cancel()
            heard.value = ""
            overlay.render(BubbleMode.LISTENING, "Anything else? Say it, or stay quiet to finish.")
            val said = voice.listenOnce()
            heard.value = null
            when {
                said.isNullOrBlank() || DONE_WORDS.containsMatchIn(said) -> overlay.render(BubbleMode.IDLE, null)
                else -> loop.submit(said, continuing = true)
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
        val tapped = async { overlay.confirm(question, byVoice) }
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
            when (YesNo.parse(said)) {
                false -> return false // anyone may say no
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
