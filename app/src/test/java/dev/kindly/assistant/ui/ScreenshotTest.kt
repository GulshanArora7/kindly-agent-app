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
// The size most Android phones report (a 1080 x 2400 screen), so the pictures match what most people see.
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class ScreenshotTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @get:Rule
    val compose = createComposeRule()

    /** [lit] is false for the Session, which belongs to no tab: the app highlights none while it is open. */
    private fun shoot(name: String, tab: Tab? = Tab.ASSISTANT, lit: Boolean = true, content: @Composable () -> Unit) {
        // Progress spinners animate forever; freezing the clock lets the picture be taken.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalStill provides true) { KindlyTheme {
                Box(Modifier.fillMaxSize()) {
                    Backdrop()
                    Column {
                        Box(Modifier.weight(1f)) { content() }
                        if (tab != null) Dock(if (lit) tab else null, onSelect = {}) { DockOrb(working = false, listening = false, onClick = {}) }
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
    fun assistantWorking() = shoot("2-assistant-working", lit = false) {
        AssistantContent(
            serviceOn = true, state = AgentState.AwaitingConfirmation("Should I tap \"Send\" in Chat?"), hearing = null,
            lastRun = sampleRuns.last(), runs = sampleRuns, micGranted = true, modelReady = true, apps = sampleApps, dryRun = false, session = true,
            onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
        )
    }

    @Test
    fun assistantReady() = shoot("2a-assistant-ready") {
        AssistantContent(
            serviceOn = true, state = AgentState.Idle, hearing = null, lastRun = sampleRuns.first(), micGranted = true,
            modelReady = true, apps = sampleApps, dryRun = true, ownerName = "Gulshan",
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

    /** Tells the test phone that a sample app is a calendar or clock app, so the direct choice is offered for it. */
    private fun pretend(pkg: String, intent: android.content.Intent) {
        val info = android.content.pm.ResolveInfo().apply {
            activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = pkg
                name = "Main"
            }
        }
        org.robolectric.Shadows.shadowOf(app.packageManager).addResolveInfoForIntent(intent.setPackage(pkg), info)
    }

    @Test
    fun calendarAppWorkedDirectly() {
        pretend("com.chat", android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_APP_CALENDAR))
        val vm = MainViewModel(app).apply {
            addApp(AppPolicy("com.video", "Video", canRead = true, canTap = true, canType = true))
            addApp(AppPolicy("com.chat", "Calendar", canRead = true, canTap = true, canType = true, connection = "calendar"))
        }
        shoot("3d-app-direct-calendar", Tab.APPS) { AppsScreen(vm, initiallyOpen = "com.chat") }
    }

    @Test
    fun clockAppWorkedDirectly() {
        pretend("com.video", android.content.Intent(android.provider.AlarmClock.ACTION_SET_ALARM))
        val vm = MainViewModel(app).apply {
            addApp(AppPolicy("com.video", "Clock", canRead = true, canTap = true, canType = false, connection = "clock"))
            addApp(AppPolicy("com.chat", "Chat", canRead = true, canTap = true, canType = true))
        }
        shoot("3e-app-direct-clock", Tab.APPS) { AppsScreen(vm, initiallyOpen = "com.video") }
    }

    @Test
    fun assistantBeforeAnyRequest() = shoot("2c-assistant-fresh") {
        AssistantContent(
            serviceOn = true, state = AgentState.Idle, hearing = null, lastRun = null, micGranted = true, modelReady = true,
            apps = sampleApps, dryRun = false, ownerName = "Gulshan",
            onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
        )
    }

    /** The same conversation in one colour theme, so the themes can be compared side by side. */
    private fun inLook(look: dev.kindly.assistant.device.Look) {
        show(look)
        try {
            shoot("look-${look.name.lowercase()}", lit = false) {
                AssistantContent(
                    serviceOn = true, state = AgentState.AwaitingConfirmation("Should I tap \"Send\" in Chat?"), hearing = null,
                    lastRun = sampleRuns.last(), runs = sampleRuns, micGranted = true, modelReady = true, apps = sampleApps, dryRun = false, session = true,
                    ownerName = "Gulshan",
                    onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
                )
            }
        } finally {
            show(dev.kindly.assistant.device.Look.MIDNIGHT)
        }
    }

    @Test fun themeMidnight() = inLook(dev.kindly.assistant.device.Look.MIDNIGHT)

    @Test fun themeDark() = inLook(dev.kindly.assistant.device.Look.DARK)

    @Test fun themeLight() = inLook(dev.kindly.assistant.device.Look.LIGHT)

    @Test
    fun lightSettings() {
        val vm = viewModelWithApps()
        vm.updateLook(dev.kindly.assistant.device.Look.LIGHT)
        try {
            shoot("light-settings", Tab.SETTINGS) { SettingsScreen(vm) }
        } finally {
            vm.updateLook(dev.kindly.assistant.device.Look.MIDNIGHT)
        }
    }

    @Test
    fun lightApps() {
        val vm = viewModelWithApps()
        vm.updateLook(dev.kindly.assistant.device.Look.LIGHT)
        try {
            shoot("light-apps", Tab.APPS) { AppsScreen(vm, initiallyOpen = "com.chat") }
        } finally {
            vm.updateLook(dev.kindly.assistant.device.Look.MIDNIGHT)
        }
    }

    /** The whole Voice page on a very tall screen, with Whisper through a service chosen, so every card can be seen at once. */
    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h3400dp-xxhdpi")
    fun voicePageInFull() {
        dev.kindly.assistant.data.Settings(app).sttEngine = dev.kindly.assistant.device.SttEngine.WHISPER
        try {
            val vm = viewModelWithApps()
            shoot("5d-voice-full", Tab.SETTINGS) { SettingsScreen(vm, initialPage = "VOICE") }
        } finally {
            dev.kindly.assistant.data.Settings(app).sttEngine = dev.kindly.assistant.device.SttEngine.PHONE
        }
    }

    /** A small phone with large text: the layout most likely to squeeze something until it breaks. */
    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h4200dp-xhdpi")
    fun voicePageOnASmallPhoneWithLargeText() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        dev.kindly.assistant.data.Settings(app).sttEngine = dev.kindly.assistant.device.SttEngine.WHISPER
        try {
            val vm = viewModelWithApps()
            shoot("5e-voice-small-large-text", Tab.SETTINGS) { SettingsScreen(vm, initialPage = "VOICE") }
        } finally {
            dev.kindly.assistant.data.Settings(app).sttEngine = dev.kindly.assistant.device.SttEngine.PHONE
            org.robolectric.RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h2600dp-xhdpi")
    fun appCardOnASmallPhoneWithLargeText() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        pretend("com.chat", android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_APP_CALENDAR))
        try {
            val vm = MainViewModel(app).apply { addApp(AppPolicy("com.chat", "Calendar", canRead = true, canTap = true, canType = true, connection = "calendar")) }
            shoot("3f-app-small-large-text", Tab.APPS) { AppsScreen(vm, initiallyOpen = "com.chat") }
        } finally {
            org.robolectric.RuntimeEnvironment.setFontScale(1f)
        }
    }

    /** A small, short phone at the phone's own size: the Assistant tab must fit, with nothing cut off. */
    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h568dp-xhdpi")
    fun assistantOnASmallPhone() = shoot("2d-assistant-small-phone") {
        AssistantContent(
            serviceOn = true, state = AgentState.Idle, hearing = null, lastRun = null, runs = emptyList(), micGranted = true, modelReady = true,
            apps = sampleApps, dryRun = false, ownerName = "Gulshan",
            onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h568dp-xhdpi")
    fun appsOnASmallPhone() {
        val vm = viewModelWithApps()
        shoot("3g-apps-small-phone", Tab.APPS) { AppsScreen(vm) }
    }

    /** A common mid-size phone (360 wide), the size most Android phones report. */
    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h740dp-xxhdpi")
    fun assistantOnAMidPhone() = shoot("2e-assistant-mid-phone") {
        AssistantContent(
            serviceOn = true, state = AgentState.Idle, hearing = null, lastRun = null, runs = emptyList(), micGranted = true, modelReady = true,
            apps = sampleApps, dryRun = false, ownerName = "Gulshan",
            onOpenAccessibility = {}, onAskForMic = {}, onGoTo = {}, onSend = {}, onTalk = {}, onStop = {},
        )
    }
}
