package dev.kindly.assistant.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.kindly.assistant.core.AgentState
import dev.kindly.assistant.core.AppPolicy
import dev.kindly.assistant.data.ActivityLog
import dev.kindly.assistant.data.RunRecord
import dev.kindly.assistant.data.StepRecord
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the real screens to PNG files under app/build/screenshots, so the interface can be
 * looked at and reviewed without a phone. Run with: ./gradlew testDebugUnitTest
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class ScreenshotTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @get:Rule
    val compose = createComposeRule()

    private fun shoot(name: String, tab: Tab? = Tab.ASSISTANT, content: @Composable () -> Unit) {
        // Progress spinners animate forever; freezing the clock lets the picture be taken.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalStill provides true) { KindlyTheme {
                Box(Modifier.fillMaxSize()) {
                    Backdrop()
                    Column {
                        Box(Modifier.weight(1f)) { content() }
                        if (tab != null) Dock(tab, onSelect = {})
                    }
                }
            } }
        }
        compose.mainClock.advanceTimeBy(600)
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    private fun viewModelWithApps() = MainViewModel(app).apply {
        addApp(AppPolicy("com.video", "Video", canRead = true, canTap = true, canType = true))
        addApp(AppPolicy("com.chat", "Chat", canRead = true, canTap = true, canType = true, confirmEveryStep = true))
        addApp(AppPolicy("com.examplebank.mobile", "Example Bank", canRead = true, canTap = false, canType = false, blockSensitive = true, confirmEveryStep = true))
    }

    private val sampleApps = listOf(
        AppPolicy("com.video", "Video", canRead = true, canTap = true, canType = true),
        AppPolicy("com.chat", "Chat", canRead = true, canTap = true, canType = true, confirmEveryStep = true),
        AppPolicy("com.maps", "Maps", canRead = true, canTap = true, canType = false),
        AppPolicy("com.examplebank.mobile", "Bank", canRead = true, canTap = false, canType = false, blockSensitive = true),
    )

    private val sampleRuns = listOf(
        RunRecord(
            id = 1, startedAt = System.currentTimeMillis() - 5 * 60_000, request = "Open Video and search for lo-fi music", dryRun = false,
            steps = listOf(
                StepRecord("open Video", "ok"),
                StepRecord("tap \"Search\"", "ok"),
                StepRecord("type \"lo-fi music\" into \"Search\"", "ok"),
                StepRecord("press Enter", "ok"),
            ),
            outcome = "Here are the results for lo-fi music.",
        ),
        RunRecord(
            id = 2, startedAt = System.currentTimeMillis() - 60_000, request = "Tell Mum I'm running late", dryRun = false,
            steps = listOf(
                StepRecord("open Chat", "ok", "Allowed"),
                StepRecord("tap \"Mum\"", "ok", "Allowed"),
                StepRecord("type \"I'm running late\" into \"Message\"", "ok", "Allowed"),
            ),
            outcome = null,
        ),
    )

    @Test
    fun intro() = shoot("0-intro", tab = null) { Intro(onDone = {}) }

    @Test
    fun assistantListening() = shoot("2b-assistant-listening") {
        AssistantContent(
            serviceOn = true, state = AgentState.Idle, hearing = "Open Chat and send hi to", lastRun = sampleRuns.first(),
            micGranted = true, modelReady = true, apps = sampleApps, dryRun = false,
            onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
        )
    }

    @Test
    fun assistantFirstRun() = shoot("1-assistant-first-run") {
        AssistantContent(
            serviceOn = false, state = AgentState.Idle, hearing = null, lastRun = null, micGranted = true,
            modelReady = false, apps = emptyList(), dryRun = true,
            onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
        )
    }

    @Test
    fun assistantWorking() = shoot("2-assistant-working") {
        AssistantContent(
            serviceOn = true, state = AgentState.AwaitingConfirmation("Should I tap \"Send\" in Chat?"), hearing = null,
            lastRun = sampleRuns.last(), micGranted = true, modelReady = true, apps = sampleApps, dryRun = false,
            onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
        )
    }

    @Test
    fun assistantReady() = shoot("2a-assistant-ready") {
        AssistantContent(
            serviceOn = true, state = AgentState.Idle, hearing = null, lastRun = sampleRuns.first(), micGranted = true,
            modelReady = true, apps = sampleApps, dryRun = true, ownerName = "Asha",
            onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
        )
    }

    @Test
    fun apps() {
        val vm = viewModelWithApps()
        shoot("3-apps", Tab.APPS) { AppsScreen(vm) }
    }

    @Test
    fun appPermissions() {
        val vm = viewModelWithApps()
        shoot("3b-app-permissions", Tab.APPS) { AppsScreen(vm, initiallyOpen = "com.chat") }
    }

    @Test
    fun bankPermissions() {
        val vm = viewModelWithApps()
        shoot("3c-sensitive-app", Tab.APPS) { AppsScreen(vm, initiallyOpen = "com.examplebank.mobile") }
    }

    @Test
    fun activity() {
        val vm = MainViewModel(app)
        ActivityLog.clear()
        ActivityLog.onStarted("Open Video and search for lo-fi music", dryRun = false)
        ActivityLog.onStep("open Video", "ok", "Allowed")
        ActivityLog.onStep("tap \"Search\"", "ok", "Allowed")
        ActivityLog.onFinished("Here are the results for lo-fi music.")
        Thread.sleep(5) // run ids are timestamps
        ActivityLog.onStarted("Pay the electricity bill", dryRun = true)
        ActivityLog.onStep("tap \"Pay now\"", "refused: sending, paying and deleting are blocked for Example Bank", "Refused")
        ActivityLog.onFinished("I stopped: sending, paying and deleting are blocked for Example Bank.")
        shoot("4-activity", Tab.ACTIVITY) { ActivityScreen(vm) }
    }

    @Test
    fun settings() {
        val vm = MainViewModel(app)
        shoot("5-settings", Tab.SETTINGS) { SettingsScreen(vm) }
    }

    @Test
    fun settingsVoicePage() {
        val vm = MainViewModel(app)
        shoot("5b-settings-voice", Tab.SETTINGS) { SettingsScreen(vm, initialPage = "VOICE") }
    }

    @Test
    fun settingsProfilePage() {
        val vm = MainViewModel(app)
        shoot("5a-settings-profile", Tab.SETTINGS) { SettingsScreen(vm, initialPage = "PROFILE") }
    }

    @Test
    fun settingsSafetyPage() {
        val vm = MainViewModel(app)
        shoot("5c-settings-safety", Tab.SETTINGS) { SettingsScreen(vm, initialPage = "SAFETY") }
    }
}
