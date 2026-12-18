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
import dev.kindly.assistant.core.FiringLimit
import dev.kindly.assistant.core.BargeIn
import dev.kindly.assistant.core.Heard
import dev.kindly.assistant.core.ListeningStatus
import dev.kindly.assistant.core.Meter
import dev.kindly.assistant.core.Profile
import dev.kindly.assistant.core.ProfileEntry
import dev.kindly.assistant.core.ProfileSource
import dev.kindly.assistant.core.Reach
import dev.kindly.assistant.core.Routine
import dev.kindly.assistant.core.RunConfig
import dev.kindly.assistant.core.Triggers
import dev.kindly.assistant.core.UserChannel
import dev.kindly.assistant.core.YesNo
import dev.kindly.assistant.device.connections.PhoneConnections
import dev.kindly.assistant.data.ActivityLog
import dev.kindly.assistant.data.SavedRoutes
import dev.kindly.assistant.data.Settings
import dev.kindly.assistant.llm.LlmFactory
import dev.kindly.assistant.core.routes.RoutePlanner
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

    /** A question is on its way to the owner, or on screen: from the loop, or from a routine or trigger asking first. */
    private fun questionPending() = loop.state.value is AgentState.AwaitingConfirmation || asking > 0
    @Volatile private var asking = 0

    /** Everything the rules for listening need to know, read afresh each time. */
    private fun bargeSituation() = BargeIn.Situation(
        interruptOn = settings.interruptByVoice, handsFree = settings.wakeWord, micAllowed = voice.hasMicPermission(),
        micReserved = MicUse.reserved, listeningToOwner = voice.isListening, speaking = voice.isSpeaking,
        taskRunning = loop.isRunning, questionPending = questionPending(), inCall = device.inCall(), locked = device.isLocked(),
    )

    /** A word that counts was heard: do what the rules say. Interrupting is never an answer to a question. */
    private fun interrupted(keyword: BargeIn.Keyword, listen: BargeIn.Listen) {
        when (BargeIn.action(listen, keyword, loop.isRunning, questionPending(), followUp?.isActive == true)) {
            BargeIn.Action.IGNORE -> Unit
            BargeIn.Action.STOP_SPEECH -> voice.stopSpeaking()
            BargeIn.Action.STOP_SPEECH_AND_LISTEN -> {
                voice.stopSpeaking()
                talk()
            }
            BargeIn.Action.STOP_EVERYTHING -> {
                val wasRunning = loop.isRunning
                stopAll()
                if (wasRunning) flash("Stopped, because you said stop.")
            }
        }
    }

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
        // "Stop" is heard during a task with hands-free; talking time is listened to when interrupting by voice is on.
        if (::stopWord.isInitialized) { if (settings.wakeWord || settings.interruptByVoice) stopWord.start() else stopWord.stop() }
    }

    /** A routine has come due. It starts now if it can; otherwise it waits for the phone to be unlocked and idle. */
    fun routineDue(routine: Routine) {
        waiting.addLast(routine to SystemClock.elapsedRealtime())
        startWaitingRoutine()
    }

    /**
     * A reminder is due. It is said aloud only if the phone is unlocked and nothing else is going
     * on; the notification is what the owner relies on, so this is a bonus. The words are only
     * spoken, never treated as a request.
     */
    /** Says a due reminder aloud and shows it over the screen. Returns false when it could not, so the caller knows nobody was told. */
    fun reminderDue(text: String): Boolean {
        // A reminder is the owner's own words coming back to them, not a task, so it is said on a locked
        // phone too, as an alarm would ring. It never talks over a call, a task or the owner speaking.
        if (loop.isRunning || voice.isListening || device.inCall()) return false
        flash("Reminder: $text")
        say("Reminder: $text")
        return true
    }

    private fun startWaitingRoutine() {
        // A routine that could not start within two hours is dropped; it will come round again.
        while (waiting.isNotEmpty() && SystemClock.elapsedRealtime() - waiting.first().second > ROUTINE_PATIENCE_MS) waiting.removeFirst()
        if (waiting.isEmpty() || startingRoutine?.isActive == true) return
        if (loop.isRunning || voice.isListening || device.isLocked() || device.inCall()) return
        val routine = waiting.removeFirst().first
        startingRoutine = scope.launch {
            followUp?.cancel()
            val go = announceAndAsk(
                routine.askFirst, "It's time for your routine: ${routine.text}. Shall I start?",
                "Starting your routine: ${routine.text}", "Starting your routine.", "Skipped your routine.",
            )
            if (go && !loop.isRunning && !device.isLocked()) loop.submit(routine.text, routine = true)
        }
    }

    /**
     * What a routine and a trigger share before they start: either ask and wait for a yes, or say
     * what is about to happen and give a moment to stop it. False when the owner did not agree.
     */
    private suspend fun announceAndAsk(askFirst: Boolean, question: String, shown: String, spoken: String, skipped: String): Boolean {
        if (askFirst) {
            val agreed = withTimeoutOrNull(ROUTINE_ASK_MS) { confirm(question) }
            if (agreed != true) {
                flash(skipped)
                return false
            }
        } else {
            flash(shown)
            say(spoken)
            delay(4000)
        }
        return true
    }

    private val firing = FiringLimit({ SystemClock.elapsedRealtime() })

    /**
     * A notification arrived. If it fits a trigger and Kindly is free right now, the trigger starts;
     * otherwise nothing happens, and it is not kept for later (the notification itself is still
     * there for the owner). What the notification says is never looked at here: only which app and
     * who from. The Notifications tool must be on, and the app must still be one Kindly may read.
     */
    private fun notificationArrived(heard: Heard) {
        if ((settings.toolReaches()["notifications"] ?: Reach.OFF) == Reach.OFF) return
        val trigger = Triggers.pick(settings.triggers(), heard, settings.policies()) ?: return
        if (loop.isRunning || voice.isListening || device.isLocked() || device.inCall() || startingRoutine?.isActive == true) return
        // Counted only now, so a notification that could not start anything does not use up the allowance.
        if (!firing.allow(trigger.id)) return
        startingRoutine = scope.launch {
            followUp?.cancel()
            val go = announceAndAsk(
                trigger.askFirst, Triggers.question(trigger),
                Triggers.announcement(trigger), Triggers.announcement(trigger), "Skipped.",
            )
            // The owner may have changed things while Kindly was asking.
            val now = settings.triggers().firstOrNull { it.id == trigger.id }
            if (go && now != null && Triggers.matches(now, heard, settings.policies()) && !loop.isRunning && !device.isLocked() && !device.inCall()) {
                loop.submit(now.text, arrived = heard)
            }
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
        SavedRoutes.init(this)
        voice = VoiceIO(
            this, stt = { settings.sttConfig() }, lock = { settings.voiceLockConfig() },
            splitSpeech = { settings.interruptByVoice && voice.hasMicPermission() },
            patience = { settings.patience },
        )
        overlay = Overlay(this, onTalk = ::talk, onStop = ::stopAll, showButton = { settings.floatingButton }, canSayStop = ::canSayStop)
        device = AccessibilityDevice(this) { settings.policies() }
        loop = AgentLoop(
            scope = scope,
            device = device,
            user = this,
            config = { RunConfig(settings.policies(), settings.dryRun, settings.allowCalls, tools = settings.toolReaches(), strictPrivacy = settings.strictPrivacy,
                whileLocked = settings.wakeWhileLocked, voiceChecked = settings.voiceLock) },
            connections = PhoneConnections(this, people = { device.contacts(it) }, policies = { settings.policies() }, searchChoice = { settings.searchChoice() }),
            clock = { PhoneConnections.now() },
            plannerFactory = { RoutePlanner(ModelPlanner(LlmFactory.create(settings)), SavedRoutes.book) },
            routes = SavedRoutes.book,
            listener = ActivityLog,
            meter = Meter { settings.takeModelCall() },
            profile = object : ProfileSource {
                override fun profile(): Profile = settings.profile
                override fun add(entry: ProfileEntry) = settings.addProfileEntry(entry)
            },
        )
        overlay.show()
        scope.launch { loop.state.collect { render(it) } }
        scope.launch { NotificationReader.arrivals.collect { notificationArrived(it) } }
        stopWord = StopListener(
            context = this, scope = scope,
            // The rules decide: never during a call, on a locked phone, with the microphone taken, or
            // while Kindly is listening to the owner. With the setting off, nothing during speech, as before.
            listenFor = { BargeIn.listen(bargeSituation()) },
            lock = { settings.voiceLockConfig() },
            moment = { voice.speechMoment() },
            onHit = ::interrupted,
        )
        wake = WakeListener(
            context = this, scope = scope,
            mayListen = {
                settings.wakeWord && !MicUse.reserved && voice.hasMicPermission() && !loop.isRunning && !voice.isListening && !voice.isSpeaking &&
                    followUp?.isActive != true && startingRoutine?.isActive != true && (!device.isLocked() || settings.wakeWhileLocked) && !device.inCall() && screenOn()
            },
            stt = { settings.sttConfig() }, lock = { settings.voiceLockConfig() },
            patience = { settings.patience },
            // A request that ran to the longest listened for in one breath is acted on, and the owner is told where it stopped.
            onRanLong = { request -> voice.speak(ListeningStatus.cutShort(request)) },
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
                    if (voice.ranLong) voice.speak(ListeningStatus.cutShort(said))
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
                // The words are shown the moment they are known; they were only ever shown, not acted on, until now.
                overlay.render(BubbleMode.WORKING, ListeningStatus.heard(it))
                // Said before the task starts: the request is acted on as heard, and the owner knows it stopped there.
                if (voice.ranLong) voice.speak(ListeningStatus.cutShort(it))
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
    override suspend fun confirm(question: String): Boolean = askOwner(question, voiceAllowed = true)

    /** For a task a notification started: only the on-screen Allow counts. A spoken yes is not listened for at all. */
    override suspend fun confirmByTap(question: String): Boolean = askOwner(question, voiceAllowed = false)

    private suspend fun askOwner(question: String, voiceAllowed: Boolean): Boolean {
        asking++
        try {
            return askOwnerNow(question, voiceAllowed)
        } finally {
            asking--
        }
    }

    private suspend fun askOwnerNow(question: String, voiceAllowed: Boolean): Boolean = coroutineScope {
        val byVoice = voiceAllowed && settings.voiceConfirm && voice.hasMicPermission()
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
