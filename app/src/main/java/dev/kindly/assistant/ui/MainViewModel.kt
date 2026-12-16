package dev.kindly.assistant.ui

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kindly.assistant.core.AppPolicy
import dev.kindly.assistant.core.AppRisk
import dev.kindly.assistant.core.AppRules
import dev.kindly.assistant.core.Profile
import dev.kindly.assistant.core.ProfileEntry
import dev.kindly.assistant.core.ReplyLanguage
import dev.kindly.assistant.core.Routine
import dev.kindly.assistant.core.Tone
import dev.kindly.assistant.core.UserFacingException
import dev.kindly.assistant.core.VoiceStrictness
import dev.kindly.assistant.core.Voiceprint
import dev.kindly.assistant.data.ActivityLog
import dev.kindly.assistant.data.Provider
import dev.kindly.assistant.data.Settings
import dev.kindly.assistant.device.AssistantService
import dev.kindly.assistant.device.RoutineScheduler
import dev.kindly.assistant.device.SpeechCapture
import dev.kindly.assistant.device.SttEngine
import dev.kindly.assistant.device.VoiceGuard
import dev.kindly.assistant.device.WhisperModels
import dev.kindly.assistant.device.WhisperSize
import dev.kindly.assistant.llm.LlmFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InstalledApp(val pkg: String, val label: String)

/** Where the "set up my voice" flow has got to. */
sealed interface Enrolment {
    data object Idle : Enrolment
    data class Downloading(val percent: Int) : Enrolment
    data class Speak(val number: Int, val total: Int, val phrase: String, val retry: Boolean) : Enrolment
    data object Done : Enrolment
    data class Failed(val message: String) : Enrolment
}

private val ENROL_PHRASES = listOf(
    "Kindly, open my messages and read the latest one",
    "Call my family and tell them I am on the way",
    "What is on this screen right now",
    "Yes, go ahead and send it",
)

/** A change waiting for the screen lock. [action] runs only after the phone's owner has confirmed. */
class PendingAuth(val reason: String, val action: () -> Unit)

/** State for all four tabs. The screens only read these values and call these functions. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)

    var provider by mutableStateOf(settings.provider)
        private set
    var model by mutableStateOf(settings.model(settings.provider))
        private set
    var apiKey by mutableStateOf(settings.apiKey(settings.provider))
        private set
    var customBaseUrl by mutableStateOf(settings.customBaseUrl)
        private set
    var dryRun by mutableStateOf(settings.dryRun)
        private set
    var speakReplies by mutableStateOf(settings.speakReplies)
        private set
    var voiceConfirm by mutableStateOf(settings.voiceConfirm)
        private set

    var floatingButton by mutableStateOf(settings.floatingButton)
        private set

    fun updateFloatingButton(value: Boolean) {
        floatingButton = value
        settings.floatingButton = value
        service.value?.refreshControls()
    }

    var conversation by mutableStateOf(settings.conversation)
        private set

    fun updateConversation(value: Boolean) {
        conversation = value
        settings.conversation = value
    }

    var allowCalls by mutableStateOf(settings.allowCalls)
        private set

    /** Whether Android has granted the Contacts and Phone permissions that phone calls need. */
    var callPermissions by mutableStateOf(false)
        private set

    fun updateAllowCalls(value: Boolean, then: () -> Unit = {}) {
        val apply = {
            allowCalls = value
            settings.allowCalls = value
            then()
        }
        if (value) guarded("Let Kindly place phone calls", apply) else apply()
    }

    // ---- Routines and hands-free ----

    var routines by mutableStateOf(settings.routines())
        private set

    private fun storeRoutines(list: List<Routine>) {
        settings.saveRoutines(list)
        routines = list
        RoutineScheduler.sync(getApplication())
    }

    /** A new routine lets Kindly start on its own, so it needs the screen lock. */
    fun addRoutine(text: String, hour: Int, minute: Int, days: Set<Int>) = guarded("Let Kindly start this on its own") {
        storeRoutines(routines + Routine(System.currentTimeMillis(), text.trim(), hour, minute, days))
    }

    fun setRoutineEnabled(routine: Routine, enabled: Boolean) {
        val apply = { storeRoutines(routines.map { if (it.id == routine.id) it.copy(enabled = enabled) else it }) }
        if (enabled) guarded("Let Kindly start this on its own", apply) else apply()
    }

    fun setRoutineAskFirst(routine: Routine, askFirst: Boolean) {
        val apply = { storeRoutines(routines.map { if (it.id == routine.id) it.copy(askFirst = askFirst) else it }) }
        if (askFirst) apply() else guarded("Let this routine start without asking", apply)
    }

    fun removeRoutine(routine: Routine) {
        RoutineScheduler.cancel(getApplication(), routine.id)
        storeRoutines(routines.filterNot { it.id == routine.id })
    }

    var wakeWord by mutableStateOf(settings.wakeWord)
        private set

    /** Hands-free listening. The model that hears the name ships inside the app, so there is nothing to download. */
    fun updateWakeWord(value: Boolean) {
        val apply = {
            wakeWord = value
            settings.wakeWord = value
            service.value?.refreshWake()
            Unit
        }
        if (value) guarded("Let Kindly listen for its name", apply) else apply()
    }

    // ---- Only respond to my voice ----

    var voiceLock by mutableStateOf(settings.voiceLock)
        private set
    var voiceEnrolled by mutableStateOf(settings.voiceprint != null)
        private set
    var voiceStrictness by mutableStateOf(settings.voiceStrictness)
        private set
    var enrolment by mutableStateOf<Enrolment>(Enrolment.Idle)
        private set
    private var enrolJob: Job? = null

    fun updateVoiceLock(value: Boolean) {
        val apply = {
            voiceLock = value
            settings.voiceLock = value
        }
        // Turning the check off lets any voice in, so that is the direction that needs the screen lock.
        if (value) apply() else guarded("Let any voice give requests", apply)
    }

    fun updateVoiceStrictness(value: VoiceStrictness) {
        val apply = {
            voiceStrictness = value
            settings.voiceStrictness = value
        }
        if (value.threshold >= voiceStrictness.threshold) apply() else guarded("Make the voice check less strict", apply)
    }

    /** Records the owner saying a few phrases and saves the result as their voiceprint. */
    fun startEnrolment() = guarded("Set up whose voice Kindly listens to") {
        enrolJob?.cancel()
        enrolJob = viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                if (!micGranted) throw UserFacingException("Allow the microphone first, on the Assistant tab.")
                if (!VoiceGuard.isModelReady(app)) {
                    enrolment = Enrolment.Downloading(0)
                    withContext(Dispatchers.IO) { VoiceGuard.download(app) { percent -> enrolment = Enrolment.Downloading(percent) } }
                }
                val samples = mutableListOf<FloatArray>()
                ENROL_PHRASES.forEachIndexed { index, phrase ->
                    var print: FloatArray? = null
                    var tries = 0
                    while (print == null) {
                        if (++tries > 3) throw UserFacingException("I couldn't hear that clearly. Try again somewhere quieter.")
                        enrolment = Enrolment.Speak(index + 1, ENROL_PHRASES.size, phrase, retry = tries > 1)
                        print = withContext(Dispatchers.IO) {
                            SpeechCapture.record(keepGoing = { isActive })?.let { VoiceGuard.voiceprint(app, it.pcm) }
                        }
                    }
                    samples += print
                }
                val owner = Voiceprint.average(samples)
                // If the recordings don't resemble each other, something went wrong (noise, two people talking).
                if (samples.any { Voiceprint.similarity(owner, it) < 0.45f }) {
                    throw UserFacingException("Those recordings didn't sound alike. Try again somewhere quieter, in your normal voice.")
                }
                settings.voiceprint = owner
                voiceEnrolled = true
                settings.voiceLock = true
                voiceLock = true
                enrolment = Enrolment.Done
            } catch (e: CancellationException) {
                enrolment = Enrolment.Idle
                throw e
            } catch (e: UserFacingException) {
                enrolment = Enrolment.Failed(e.message ?: "That didn't work.")
            } catch (e: Exception) {
                enrolment = Enrolment.Failed("That didn't work: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun closeEnrolment() {
        enrolJob?.cancel()
        enrolment = Enrolment.Idle
    }

    fun forgetVoice() = guarded("Delete your voiceprint") {
        settings.voiceprint = null
        settings.voiceLock = false
        voiceEnrolled = false
        voiceLock = false
    }

    // ---- Speech recognition ----
    var sttEngine by mutableStateOf(settings.sttEngine)
        private set
    var sttBaseUrl by mutableStateOf(settings.sttBaseUrl)
        private set
    var sttModel by mutableStateOf(settings.sttModel)
        private set
    var sttKey by mutableStateOf(settings.sttKey)
        private set
    var sttLanguage by mutableStateOf(settings.sttLanguage)
        private set
    var sttUnsaved by mutableStateOf(false)
        private set
    var sttLocalSize by mutableStateOf(settings.sttLocalSize)
        private set

    /** Progress of the on-phone model download from 0 to 100, or null when nothing is downloading. */
    var whisperDownload by mutableStateOf<Int?>(null)
        private set
    var sttNote by mutableStateOf<String?>(null)
        private set

    fun isWhisperReady(size: WhisperSize): Boolean = WhisperModels.isReady(getApplication(), size)

    fun selectWhisperSize(size: WhisperSize) {
        val apply = {
            sttLocalSize = size
            settings.sttLocalSize = size
        }
        if (isWhisperReady(size)) apply() else downloadWhisper(size, apply)
        service.value?.warmSpeech()
    }

    private fun downloadWhisper(size: WhisperSize, then: () -> Unit) {
        if (whisperDownload != null) return
        whisperDownload = 0
        sttNote = null
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { WhisperModels.download(getApplication(), size) { whisperDownload = it } }
                then()
                sttNote = "The ${size.label.lowercase()} model is ready."
            } catch (e: UserFacingException) {
                sttNote = e.message
            } catch (e: Exception) {
                sttNote = "The download failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                whisperDownload = null
            }
        }
    }

    /** Switching to Whisper sends your voice to a service, so it needs the screen lock. */
    fun selectSttEngine(value: SttEngine) {
        val apply = {
            sttEngine = value
            settings.sttEngine = value
        }
        when {
            // The voice check needs Kindly's own recording, which only the Whisper engines use.
            voiceLock && !value.recordsItself -> sttNote = "Turn off \"Only respond to my voice\" before choosing this engine."
            value == SttEngine.WHISPER -> guarded("Send your voice to a transcription service", apply)
            value == SttEngine.LOCAL && !WhisperModels.isReady(getApplication(), sttLocalSize) -> downloadWhisper(sttLocalSize) { apply() }
            else -> apply()
        }
    }

    fun editStt(baseUrl: String = sttBaseUrl, model: String = sttModel, key: String = sttKey, language: String = sttLanguage) {
        sttBaseUrl = baseUrl
        sttModel = model
        sttKey = key
        sttLanguage = language
        sttUnsaved = true
    }

    fun saveStt() {
        val store = {
            settings.sttBaseUrl = sttBaseUrl
            settings.sttModel = sttModel
            settings.sttKey = sttKey
            settings.sttLanguage = sttLanguage
            sttBaseUrl = settings.sttBaseUrl
            sttUnsaved = false
        }
        if (sttBaseUrl.trim().trimEnd('/') != settings.sttBaseUrl) guarded("Change where your voice is sent", store) else store()
    }

    fun updateVoiceConfirm(value: Boolean) {
        voiceConfirm = value
        settings.voiceConfirm = value
    }
    var protectSettings by mutableStateOf(settings.protectSettings)
        private set
    var dailyLimit by mutableStateOf(settings.dailyLimit)
        private set
    var usedToday by mutableStateOf(settings.usedToday)
        private set
    var policies by mutableStateOf(settings.policies())
        private set
    var micGranted by mutableStateOf(false)
        private set

    /** Who the owner is to Kindly. Shown and edited on the Profile page. */
    var profile by mutableStateOf(settings.profile)
        private set

    private fun store(value: Profile) {
        settings.profile = value
        profile = settings.profile
    }

    fun saveIdentity(name: String, callMe: String) = store(profile.copy(name = name, callMe = callMe))

    fun updateUseName(value: Boolean) = store(profile.copy(useName = value))

    fun updateTone(value: Tone) = store(profile.copy(tone = value))

    fun updateReplyLanguage(value: ReplyLanguage) = store(profile.copy(language = value))

    fun addProfileEntry(entry: ProfileEntry) {
        settings.addProfileEntry(entry)
        profile = settings.profile
    }

    fun removeProfileEntry(entry: ProfileEntry) = store(profile.copy(entries = profile.entries - entry))

    /** Making an entry shareable is the direction that needs the screen lock; hiding one never does. */
    fun setEntryPrivate(entry: ProfileEntry, private: Boolean) {
        val apply = { store(profile.copy(entries = profile.entries.map { if (it == entry) it.copy(private = private) else it })) }
        if (private) apply() else guarded("Let this be shared with your model when needed", apply)
    }

    /** Whether the phone has a PIN, pattern, password or biometric lock at all. */
    var deviceSecure by mutableStateOf(false)
        private set
    var pendingAuth by mutableStateOf<PendingAuth?>(null)
        private set

    /** False until the welcome pages have been seen once. */
    var introSeen by mutableStateOf(settings.introSeen)
        private set

    fun finishIntro(name: String = "") {
        if (name.isNotBlank()) store(profile.copy(name = name.trim(), callMe = name.trim().substringBefore(' ')))
        settings.introSeen = true
        introSeen = true
    }
    private var unlockedUntil = 0L

    val service = AssistantService.instance
    val runs = ActivityLog.runs

    /** A model is chosen and has what it needs to be called. */
    val modelReady: Boolean
        get() = model.isNotBlank() &&
            if (provider == Provider.CUSTOM) customBaseUrl.isNotBlank() else apiKey.isNotBlank()

    init {
        ActivityLog.init(app)
    }

    fun refresh() {
        val app = getApplication<Application>()
        micGranted = app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        deviceSecure = (app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure
        callPermissions = app.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
            app.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        usedToday = settings.usedToday
        profile = settings.profile
    }

    // ---- Screen-lock gate ----
    // Any change that gives the assistant more room, or changes where your screen text is sent,
    // goes through here. Tightening never asks.

    private fun guarded(reason: String, action: () -> Unit) {
        val open = !protectSettings || !deviceSecure || SystemClock.elapsedRealtime() < unlockedUntil
        if (open) action() else pendingAuth = PendingAuth(reason, action)
    }

    fun authSucceeded() {
        unlockedUntil = SystemClock.elapsedRealtime() + UNLOCK_WINDOW_MS
        val waiting = pendingAuth
        pendingAuth = null
        waiting?.action?.invoke()
    }

    fun authCancelled() {
        pendingAuth = null
    }

    /** For revealing the key on screen. */
    fun withUnlock(reason: String, action: () -> Unit) = guarded(reason, action)

    // ---- Model ----

    // The model, key and address are typed as drafts and only take effect on Save, so a half-typed
    // key is never used and it is clear when a change has been stored.

    /** True while the fields hold something that has not been saved yet. */
    var modelUnsaved by mutableStateOf(false)
        private set

    /** Feedback under the buttons: "Saved.", the result of a test, or what went wrong. */
    var modelNote by mutableStateOf<String?>(null)
        private set
    var modelTesting by mutableStateOf(false)
        private set

    fun selectProvider(value: Provider) = guarded("Change where screen text is sent") {
        settings.provider = value
        provider = value
        model = settings.model(value)
        apiKey = settings.apiKey(value)
        modelUnsaved = false
        modelNote = null
    }

    fun updateModel(value: String) {
        model = value
        modelUnsaved = true
    }

    fun updateApiKey(value: String) {
        apiKey = value
        modelUnsaved = true
    }

    fun updateCustomBaseUrl(value: String) {
        customBaseUrl = value
        modelUnsaved = true
    }

    fun saveModel(then: () -> Unit = {}) {
        val store = {
            settings.setModel(provider, model)
            settings.setApiKey(provider, apiKey)
            settings.customBaseUrl = customBaseUrl
            model = settings.model(provider)
            customBaseUrl = settings.customBaseUrl
            modelUnsaved = false
            modelNote = "Saved."
            then()
        }
        // A new server address changes where screen text goes, so it needs the screen lock.
        if (customBaseUrl.trim().trimEnd('/') != settings.customBaseUrl) guarded("Change where screen text is sent", store) else store()
    }

    /** Saves, then sends one tiny request to check that the key and the model name are accepted. */
    fun testModel() = saveModel {
        modelTesting = true
        modelNote = "Testing…"
        viewModelScope.launch {
            modelNote = withContext(Dispatchers.IO) {
                try {
                    LlmFactory.create(settings).complete("Reply with the single word OK.", "Say OK.")
                    "It works. The model answered."
                } catch (e: UserFacingException) {
                    e.message ?: "The test failed."
                } catch (e: Exception) {
                    "The test failed: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            modelTesting = false
        }
    }

    // ---- Behaviour and limits ----

    fun updateDryRun(value: Boolean) {
        val apply = {
            dryRun = value
            settings.dryRun = value
        }
        if (value) apply() else guarded("Let the assistant act for real", apply)
    }

    fun updateProtectSettings(value: Boolean) {
        val apply = {
            protectSettings = value
            settings.protectSettings = value
        }
        if (value) apply() else guarded("Turn off the settings lock", apply)
    }

    fun updateDailyLimit(value: Int) {
        val apply = {
            dailyLimit = value
            settings.dailyLimit = value
        }
        if (value <= dailyLimit) apply() else guarded("Raise the daily request limit", apply)
    }

    fun updateSpeakReplies(value: Boolean) {
        speakReplies = value
        settings.speakReplies = value
    }

    // ---- Allowed apps ----

    fun addApp(policy: AppPolicy) {
        if (AppRules.risk(policy.pkg) == AppRisk.BLOCKED || policies.any { it.pkg == policy.pkg }) return
        guarded("Allow ${policy.label}") { save(policies + policy) }
    }

    fun updatePolicy(policy: AppPolicy) {
        val old = policies.firstOrNull { it.pkg == policy.pkg } ?: return
        val apply = { save(policies.map { if (it.pkg == policy.pkg) policy else it }) }
        if (policy.loosens(old)) guarded("Give the assistant more room in ${policy.label}", apply) else apply()
    }

    fun removeApp(pkg: String) = save(policies.filterNot { it.pkg == pkg })

    private fun save(list: List<AppPolicy>) {
        policies = list
        settings.savePolicies(list)
    }

    /** Apps with a launcher icon that can be allowed and are not on the list yet. */
    fun installedApps(): List<InstalledApp> {
        val pm = getApplication<Application>().packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val allowed = policies.map { it.pkg }.toSet()
        return pm.queryIntentActivities(launcher, 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .distinctBy { it.pkg }
            .filter { AppRules.risk(it.pkg) != AppRisk.BLOCKED && it.pkg !in allowed }
            .sortedBy { it.label.lowercase() }
    }

    // ---- Assistant ----

    fun run(text: String) {
        service.value?.submit(text)
    }

    fun talk() {
        service.value?.talk()
    }

    fun stop() {
        service.value?.stopAll()
    }

    fun clearHistory() = ActivityLog.clear()

    private companion object {
        /** After one successful check, further changes in the next two minutes do not ask again. */
        const val UNLOCK_WINDOW_MS = 2 * 60 * 1000L
    }
}
