package dev.kindly.assistant.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import dev.kindly.assistant.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.kindly.assistant.core.AppPolicy
import dev.kindly.assistant.core.AppRisk
import dev.kindly.assistant.core.AppRules
import dev.kindly.assistant.core.EntryKind
import dev.kindly.assistant.core.ProfileEntry
import dev.kindly.assistant.core.ReplyLanguage
import dev.kindly.assistant.core.Routines
import dev.kindly.assistant.core.Tone
import dev.kindly.assistant.core.VoiceStrictness
import dev.kindly.assistant.data.Provider
import dev.kindly.assistant.data.RunRecord
import dev.kindly.assistant.device.SttEngine
import dev.kindly.assistant.device.WhisperSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

// ---------------------------------------------------------------- Apps

/** The three ways to let the assistant into an app, from least to most. */
private enum class Level(val title: String, val detail: String) {
    LOOK("Look only", "Reads the screen to answer your questions. Touches nothing."),
    NAVIGATE("Navigate", "Also taps and scrolls to get around."),
    FULL("Full help", "Also types text, such as searches and messages."),
}

private val AppPolicy.level: Level
    get() = when {
        canType -> Level.FULL
        canTap -> Level.NAVIGATE
        else -> Level.LOOK
    }

private fun AppPolicy.at(level: Level) =
    copy(canRead = true, canTap = level != Level.LOOK, canType = level == Level.FULL)

private fun AppPolicy.caution(): String = when {
    level == Level.LOOK -> "Changes nothing"
    confirmEveryStep -> "Asks every step"
    blockSensitive -> "Never sends or pays"
    else -> "Asks before sending"
}

/** The access level as a coloured tag: teal for looking, indigo for navigating, amber for full help. */
@Composable
private fun LevelBadge(level: Level) {
    val colors = MaterialTheme.colorScheme
    // Cooler for the cautious levels, warmer as it is allowed to do more.
    val (background, foreground) = when (level) {
        Level.LOOK -> Color.White.copy(alpha = 0.12f) to Color.White
        Level.NAVIGATE -> Color(0xFF7C3AED).copy(alpha = 0.30f) to Color(0xFFE2D4FF)
        Level.FULL -> Ember.copy(alpha = 0.26f) to Color(0xFFFFD9C7)
    }
    Surface(color = background, contentColor = foreground, shape = RoundedCornerShape(50)) {
        Text(
            level.title,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** What a newly added app starts with: the least that is useful, and the strictest for sensitive apps. */
private fun starterPolicy(app: InstalledApp): AppPolicy {
    val sensitive = AppRules.risk(app.pkg) == AppRisk.HIGH
    return AppPolicy(
        pkg = app.pkg,
        label = app.label,
        canRead = true,
        canTap = !sensitive,
        canType = false,
        blockSensitive = sensitive,
        confirmEveryStep = sensitive,
    )
}

@Composable
fun AppsScreen(vm: MainViewModel, initiallyOpen: String? = null) {
    var picking by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<AppPolicy?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title") {
                Hero("Permissions", "Allowed apps", "It never reads or touches anything else.") {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        HeroPill(if (vm.policies.size == 1) "1 app allowed" else "${vm.policies.size} apps allowed")
                        Row(
                            Modifier.clip(RoundedCornerShape(50)).background(Ember).clickable { picking = true }.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Text("Add app", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
            if (vm.policies.isEmpty()) {
                item(key = "empty") {
                    SectionCard("Nothing allowed yet") {
                        Text(
                            "Add the apps you want help with. For each one you choose how much it may do, " +
                                "and what happens before it sends, pays or deletes.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(vm.policies, key = { it.pkg }) { policy ->
                PolicyCard(policy, startOpen = policy.pkg == initiallyOpen, onChange = vm::updatePolicy, onRemove = { vm.removeApp(policy.pkg) })
            }
        }
    }

    if (picking) {
        AppPicker(
            apps = remember { vm.installedApps() },
            onPick = {
                picking = false
                draft = starterPolicy(it)
            },
            onClose = { picking = false },
        )
    }
    draft?.let { current ->
        AlertDialog(
            onDismissRequest = { draft = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(current.pkg, current.label, 36.dp)
                    Text("Allow ${current.label}", modifier = Modifier.padding(start = 12.dp))
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) { PolicyEditor(current) { draft = it } }
            },
            confirmButton = {
                Button(onClick = {
                    vm.addApp(current)
                    draft = null
                }) { Text("Allow") }
            },
            dismissButton = { TextButton(onClick = { draft = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PolicyCard(policy: AppPolicy, startOpen: Boolean, onChange: (AppPolicy) -> Unit, onRemove: () -> Unit) {
    var open by rememberSaveable(policy.pkg) { mutableStateOf(startOpen) }
    val colors = MaterialTheme.colorScheme

    Column(Modifier.fillMaxWidth().glass(radius = 24.dp).animateContentSize(spring(dampingRatio = 0.85f, stiffness = 320f))) {
        Row(
            Modifier.fillMaxWidth().press { open = !open }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(policy.pkg, policy.label, 52.dp)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(policy.label, style = MaterialTheme.typography.titleLarge, color = Color.White)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LevelBadge(policy.level)
                    Text(
                        policy.caution(),
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Icon(
                if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (open) "Hide options" else "Show options",
                tint = colors.onSurfaceVariant,
            )
        }
        if (open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                PolicyEditor(policy, onChange)
                TextButton(onClick = onRemove, modifier = Modifier.align(Alignment.End)) {
                    Text("Remove ${policy.label}", color = colors.error)
                }
            }
        }
    }
}

/** The permission choices for one app. Used both when adding an app and when editing it later. */
@Composable
private fun PolicyEditor(policy: AppPolicy, onChange: (AppPolicy) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (AppRules.risk(policy.pkg) == AppRisk.HIGH) {
            Surface(color = colors.tertiaryContainer, shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.onTertiaryContainer, modifier = Modifier.size(20.dp))
                    Text(
                        "This looks like a money, security or system app, so it starts on the strictest settings.",
                        modifier = Modifier.padding(start = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onTertiaryContainer,
                    )
                }
            }
        }

        Text("How much it may do", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        Level.entries.forEach { level ->
            val selected = policy.level == level
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onChange(policy.at(level)) },
                shape = RoundedCornerShape(14.dp),
                color = if (selected) colors.primaryContainer else colors.surfaceContainerLowest,
                border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant),
            ) {
                Row(Modifier.padding(end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selected, onClick = { onChange(policy.at(level)) })
                    Column {
                        Text(level.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(level.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }

        if (policy.level != Level.LOOK) {
            Text(
                "Before it sends, pays or deletes",
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Ask me", !policy.blockSensitive) { onChange(policy.copy(blockSensitive = false)) }
                Choice("Never allow", policy.blockSensitive) { onChange(policy.copy(blockSensitive = true)) }
            }
            SwitchRow(
                "Ask before every step",
                "Each tap and each bit of typing waits for your OK.",
                policy.confirmEveryStep,
            ) { onChange(policy.copy(confirmEveryStep = it)) }
        }
        if (AppRules.risk(policy.pkg) == AppRisk.NORMAL) {
            SwitchRow(
                "See the screen as a picture",
                "For apps that show little text, such as shopping apps. A picture of this app's screen is sent to your model with each step. It cannot be masked the way text is, and it costs a little more.",
                policy.canSee,
            ) { onChange(policy.copy(canSee = it)) }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
        } else null,
    )
}

@Composable
private fun AppPicker(apps: List<InstalledApp>, onPick: (InstalledApp) -> Unit, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = if (query.isBlank()) apps else apps.filter { it.label.contains(query.trim(), ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text("Add an app") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.pkg }) { app ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(app) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(app.pkg, app.label, 36.dp)
                            Text(app.label, modifier = Modifier.padding(start = 14.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
    )
}

// ---------------------------------------------------------------- Activity

@Composable
fun ActivityScreen(vm: MainViewModel) {
    val runs by vm.runs.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "title") {
            Hero("History", "Activity", "Everything it was asked and did. Kept on this phone only.") {
                if (runs.isNotEmpty()) {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HeroPill(if (runs.size == 1) "1 request" else "${runs.size} requests")
                        Surface(
                            onClick = { confirmClear = true },
                            color = Color.White,
                            contentColor = Night,
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                "Clear",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
        if (runs.isEmpty()) {
            item(key = "empty") {
                SectionCard("Nothing yet") {
                    Text("Requests and the steps taken for them will show up here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        items(runs.asReversed(), key = { it.id }) { run -> RunCard(run) }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all activity?") },
            text = { Text("This removes the history from this phone. It cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearHistory()
                    confirmClear = false
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RunCard(run: RunRecord) {
    var open by rememberSaveable(run.id) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().glass(radius = 24.dp).animateContentSize(spring(dampingRatio = 0.85f, stiffness = 320f))
            .press(enabled = run.steps.isNotEmpty()) { open = !open },
    ) {
        val refused = run.steps.any { !it.result.startsWith("ok") && it.result != "dry run" }
        Row(Modifier.padding(16.dp)) {
          Box(
              Modifier.padding(end = 14.dp).size(40.dp).clip(CircleShape).background((if (refused) colors.tertiary else Ember).copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center,
          ) {
              Icon(
                  if (refused) Icons.Filled.Warning else Icons.Filled.Check,
                  contentDescription = if (refused) "Something was refused or failed" else "Went through",
                  tint = if (refused) colors.tertiary else Ember,
                  modifier = Modifier.size(20.dp),
              )
          }
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                buildString {
                    append(DateUtils.getRelativeTimeSpanString(run.startedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
                    if (run.dryRun) append(" · dry run")
                    if (run.steps.isNotEmpty()) append(" · ${run.steps.size} ${if (run.steps.size == 1) "step" else "steps"}")
                    if (run.totalMillis >= 1000) {
                        append(" · took ${run.totalMillis / 1000}s")
                        if (run.modelMillis >= 1000) append(", ${run.modelMillis / 1000}s waiting for the model")
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
            Text(run.request, style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text(run.outcome ?: "In progress…", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (open) {
                Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    run.steps.forEach { StepLine(it) }
                }
            } else if (run.steps.isNotEmpty()) {
                Text("Show steps", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
          }
        }
    }
}

// ---------------------------------------------------------------- Settings

/** Walks the owner through recording their voice. */
@Composable
private fun EnrolmentDialog(vm: MainViewModel) {
    val state = vm.enrolment
    if (state == Enrolment.Idle) return
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                when (state) {
                    is Enrolment.Downloading -> "Getting the voice model"
                    is Enrolment.Speak -> "Phrase ${state.number} of ${state.total}"
                    Enrolment.Done -> "Your voice is set up"
                    is Enrolment.Failed -> "That didn't work"
                    Enrolment.Idle -> ""
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (state) {
                    is Enrolment.Downloading -> Text("Downloading, ${state.percent}%. This happens once.")
                    is Enrolment.Speak -> {
                        Text(if (state.retry) "I didn't catch that. Please say it again:" else "Say this out loud, in your normal voice:")
                        Text("“${state.phrase}”", style = MaterialTheme.typography.titleLarge, color = Ember)
                        Text("It moves on by itself when you stop talking.", style = MaterialTheme.typography.bodySmall)
                    }
                    Enrolment.Done -> Text("Kindly will now ignore other voices. If it turns you away too often, choose Relaxed; if others get through, choose Strict.")
                    is Enrolment.Failed -> Text(state.message)
                    Enrolment.Idle -> Unit
                }
            }
        },
        confirmButton = {
            TextButton(onClick = vm::closeEnrolment) {
                Text(if (state == Enrolment.Done || state is Enrolment.Failed) "Close" else "Cancel")
            }
        },
    )
}

private enum class SettingsPage(val title: String, val blurb: String) {
    PROFILE("Profile", "Who you are to Kindly"),
    MODEL("Model", "Which AI does the thinking"),
    VOICE("Voice and speech", "How it hears you and speaks"),
    SAFETY("Safety", "Limits and locks"),
    CALLS("Phone calls", "Calling your contacts"),
    ROUTINES("Routines", "Things it does at set times"),
    PRIVACY("Privacy", "What is sent, and what never is"),
}

/**
 * Settings is a hub of six categories, each opening into its own page, so a new feature gets a
 * home without making one endless scroll.
 */
@Composable
fun SettingsScreen(vm: MainViewModel, onAskForCalls: () -> Unit = {}, initialPage: String? = null) {
    var open by rememberSaveable { mutableStateOf(initialPage) }
    val page = SettingsPage.entries.firstOrNull { it.name == open }
    BackHandler(enabled = page != null) { open = null }

    // Most settings take effect the moment they are changed. This shows that it happened.
    val stored = listOf(
        vm.provider, vm.dryRun, vm.protectSettings, vm.dailyLimit, vm.speakReplies, vm.voiceConfirm, vm.conversation,
        vm.floatingButton, vm.allowCalls, vm.wakeWord, vm.voiceLock, vm.voiceStrictness, vm.sttEngine, vm.sttLocalSize,
        vm.profile, vm.routines, vm.policies, vm.modelNote == "Saved.", vm.sttUnsaved,
    ).hashCode()
    var justSaved by remember { mutableStateOf(false) }
    var seen by remember { mutableStateOf(stored) }
    LaunchedEffect(stored) {
        if (stored != seen) {
            seen = stored
            justSaved = true
            delay(2500)
            justSaved = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (page == null) {
            val protections = 3 + (if (vm.dryRun) 1 else 0) + (if (vm.protectSettings && vm.deviceSecure) 1 else 0)
            Hero(
                "Settings",
                "$protections of 5 protections on",
                if (protections == 5) "Everything is locked down." else "Open Privacy or Safety to see what to tighten.",
            )
            SavedLine(justSaved)
            SettingsPage.entries.forEach { item -> HubRow(item, status(item, vm)) { open = item.name } }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                GlassDot(modifier = Modifier.clip(CircleShape).clickable { open = null }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to settings", tint = Color.White)
                }
                Column(Modifier.padding(start = 14.dp)) {
                    Text("Settings", style = MaterialTheme.typography.labelLarge, color = Mist)
                    Text(page.title, color = Color.White, fontSize = 26.sp, lineHeight = 32.sp)
                }
            }
            SavedLine(justSaved)
            when (page) {
                SettingsPage.MODEL -> ModelSettings(vm, onAskForCalls)
                SettingsPage.VOICE -> VoiceSettings(vm, onAskForCalls)
                SettingsPage.SAFETY -> SafetySettings(vm, onAskForCalls)
                SettingsPage.CALLS -> CallSettings(vm, onAskForCalls)
                SettingsPage.ROUTINES -> RoutineSettings(vm)
                SettingsPage.PROFILE -> ProfileSettings(vm, onAskForCalls)
                SettingsPage.PRIVACY -> PrivacySettings(vm, onAskForCalls)
            }
        }
    }
}

/** Shown where a Save button would be, when there is nothing left to save. */
@Composable
private fun SavedMark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Ember, modifier = Modifier.size(18.dp))
        Text("Saved", modifier = Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

/** Tells the owner their change has been kept, since most settings have no Save button to press. */
@Composable
private fun SavedLine(justSaved: Boolean) {
    Row(Modifier.fillMaxWidth().glass(radius = 14.dp, lifted = justSaved).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = if (justSaved) Ember else Mist, modifier = Modifier.size(18.dp))
        Text(
            if (justSaved) "Saved" else "Changes are saved as you make them. Fields with a Save button are saved when you tap it.",
            modifier = Modifier.padding(start = 10.dp),
            style = if (justSaved) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            color = if (justSaved) Color.White else Mist,
        )
    }
}

/** One line under each category on the hub: its current state in a few words. */
private fun status(page: SettingsPage, vm: MainViewModel): String = when (page) {
    SettingsPage.MODEL -> when {
        !vm.modelReady -> "Needs a model and a key"
        else -> "${vm.provider.label} · ${vm.model}"
    }
    SettingsPage.VOICE -> vm.sttEngine.label + (if (vm.voiceLock) " · only your voice" else "") + (if (vm.wakeWord) " · hands-free" else "")
    SettingsPage.SAFETY -> (if (vm.dryRun) "Dry run on" else "Acting for real") + " · ${vm.usedToday} of ${vm.dailyLimit} requests today"
    SettingsPage.CALLS -> when {
        !vm.allowCalls -> "Off"
        !vm.callPermissions -> "Needs permissions"
        else -> "On · asks before every call"
    }
    SettingsPage.PROFILE -> when {
        vm.profile.displayName.isBlank() && vm.profile.entries.isEmpty() -> "Tell Kindly who you are"
        vm.profile.entries.isEmpty() -> vm.profile.displayName
        else -> listOf(vm.profile.displayName, "${vm.profile.entries.size} things known").filter { it.isNotBlank() }.joinToString(" · ")
    }
    SettingsPage.ROUTINES -> when (val on = vm.routines.count { it.enabled }) {
        0 -> if (vm.routines.isEmpty()) "None yet" else "All switched off"
        1 -> "1 routine on"
        else -> "$on routines on"
    }
    SettingsPage.PRIVACY -> page.blurb
}

@Composable
private fun HubRow(page: SettingsPage, status: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().glass().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassDot(size = 46.dp) {
            when (page) {
                SettingsPage.MODEL -> Icon(Icons.Filled.Build, contentDescription = null, tint = Ember, modifier = Modifier.size(22.dp))
                SettingsPage.VOICE -> Icon(painterResource(R.drawable.ic_mic), contentDescription = null, tint = Ember, modifier = Modifier.size(22.dp))
                SettingsPage.SAFETY -> Icon(Icons.Filled.Lock, contentDescription = null, tint = Ember, modifier = Modifier.size(22.dp))
                SettingsPage.CALLS -> Icon(Icons.Filled.Call, contentDescription = null, tint = Ember, modifier = Modifier.size(22.dp))
                SettingsPage.PROFILE -> Icon(Icons.Filled.Person, contentDescription = null, tint = Ember, modifier = Modifier.size(22.dp))
                SettingsPage.ROUTINES -> Icon(Icons.Filled.DateRange, contentDescription = null, tint = Ember, modifier = Modifier.size(22.dp))
                SettingsPage.PRIVACY -> Icon(Icons.Filled.Info, contentDescription = null, tint = Ember, modifier = Modifier.size(22.dp))
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(page.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(status, style = MaterialTheme.typography.bodySmall, color = Mist, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Mist)
    }
}

@Composable
private fun ModelSettings(vm: MainViewModel, onAskForCalls: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var showKey by remember { mutableStateOf(false) }
        SectionCard("Model") {
            Column {
                Provider.entries.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.selectProvider(option) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = vm.provider == option, onClick = { vm.selectProvider(option) })
                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (vm.provider == Provider.CUSTOM) {
                OutlinedTextField(
                    value = vm.customBaseUrl,
                    onValueChange = vm::updateCustomBaseUrl,
                    label = { Text("Server address") },
                    placeholder = { Text("https://my-server.example/v1") },
                    supportingText = { Text("Must start with https://") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = vm.model,
                onValueChange = vm::updateModel,
                label = { Text("Model") },
                placeholder = { Text(vm.provider.modelHint) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.apiKey,
                onValueChange = vm::updateApiKey,
                label = { Text(if (vm.provider == Provider.CUSTOM) "Key (optional)" else "API key") },
                supportingText = { Text("Stored encrypted on this phone. Sent only to this provider.") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = {
                        if (showKey) showKey = false else vm.withUnlock("Show your API key") { showKey = true }
                    }) { Text(if (showKey) "Hide" else "Show") }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (vm.modelUnsaved) Button(onClick = { vm.saveModel() }) { Text("Save") } else SavedMark()
                OutlinedButton(onClick = vm::testModel, enabled = !vm.modelTesting) { Text("Test connection") }
            }
            val note = vm.modelNote
            Text(
                text = when {
                    vm.modelUnsaved -> "You have changes that are not saved yet."
                    note != null -> note
                    else -> "Test connection sends one tiny request to check your key and model name."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (vm.modelUnsaved) colors.tertiary else colors.onSurfaceVariant,
            )
        }
}

@Composable
private fun VoiceSettings(vm: MainViewModel, onAskForCalls: () -> Unit) {
    val colors = MaterialTheme.colorScheme
        SectionCard("Only respond to my voice") {
            Text(
                "Kindly learns your voice and ignores requests and spoken answers from anyone else. It runs on this phone, and your voiceprint never leaves it.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (vm.voiceEnrolled) {
                SwitchRow(
                    "Only respond to my voice",
                    if (vm.sttEngine.recordsItself) "Other voices are ignored. Typing and tapping still work."
                    else "Needs one of the Whisper speech engines, chosen below.",
                    vm.voiceLock,
                    vm::updateVoiceLock,
                )
                Text("How sure it must be", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoiceStrictness.entries.forEach { level ->
                        Choice(level.label, vm.voiceStrictness == level) { vm.updateVoiceStrictness(level) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = vm::startEnrolment) { Text("Record again") }
                    TextButton(onClick = vm::forgetVoice) { Text("Delete my voiceprint", color = colors.error) }
                }
            } else {
                Button(onClick = vm::startEnrolment) { Text("Set up my voice") }
                Text(
                    "You'll say four short phrases. The first time, it downloads a 27 MB voice model.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Text(
                "This keeps other people, a TV or a child from setting Kindly off. It is not a lock: a recording of you could pass, so the Allow prompts stay as they are.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        SectionCard("Hands-free") {
            SwitchRow(
                "Say \"Kindly\" to start",
                "Say \"Kindly, open my messages\" with no button. It listens only while the phone is unlocked and the screen is on, and everything it hears stays on the phone.",
                vm.wakeWord,
                vm::updateWakeWord,
            )
            Text(
                "A small listening model inside the app hears the name, within about half a second, and nothing is sent anywhere until a request follows it. The microphone stays open while it listens, so expect more battery use and the phone's green microphone dot. With \"Only respond to my voice\" on, other voices are ignored.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (vm.wakeWord) {
                val running by vm.service.collectAsState()
                val heard by (running?.handsFreeStatus ?: remember { MutableStateFlow("Turn on Kindly assistant in Accessibility settings.") }).collectAsState()
                Column(Modifier.fillMaxWidth().glass(radius = 14.dp, lifted = true).padding(12.dp)) {
                    Text("What it last heard", style = MaterialTheme.typography.labelLarge, color = Ember)
                    Text(heard, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
                Text(
                    if (vm.sttEngine.recordsItself) {
                        "Say it in one go: \"Kindly, open my messages\". Or say \"Kindly\", wait for the tone, then speak."
                    } else {
                        "Say \"Kindly\", wait for the tone, then say what you want. To say it all in one go, choose one of the Whisper speech engines below."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }

        SectionCard("Speech recognition") {
            Column {
                SttEngine.entries.forEach { engine ->
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.selectSttEngine(engine) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = vm.sttEngine == engine, onClick = { vm.selectSttEngine(engine) })
                        Column {
                            Text(engine.label, style = MaterialTheme.typography.bodyLarge)
                            Text(engine.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            val downloading = vm.whisperDownload
            if (downloading != null) {
                Text("Downloading the speech model, $downloading%. This happens once.", color = Ember, style = MaterialTheme.typography.bodyMedium)
            }
            vm.sttNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.tertiary) }
            if (vm.sttEngine == SttEngine.LOCAL) {
                Text("Model size", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WhisperSize.entries.forEach { size ->
                        Choice("${size.label} · ${size.megabytes} MB", vm.sttLocalSize == size) { vm.selectWhisperSize(size) }
                    }
                }
                Text(
                    "Small is quicker. Medium is more accurate, especially with names and accents, and takes about twice as long. Choosing one you don't have yet downloads it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (vm.sttEngine == SttEngine.WHISPER) {
                OutlinedTextField(
                    value = vm.sttBaseUrl,
                    onValueChange = { vm.editStt(baseUrl = it) },
                    label = { Text("Service address") },
                    supportingText = { Text("OpenAI: https://api.openai.com/v1 · Groq: https://api.groq.com/openai/v1") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = vm.sttModel,
                    onValueChange = { vm.editStt(model = it) },
                    label = { Text("Transcription model") },
                    supportingText = { Text("The name from that service's documentation, such as whisper-1 or whisper-large-v3.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = vm.sttKey,
                    onValueChange = { vm.editStt(key = it) },
                    label = { Text("Key for that service") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = vm.sttLanguage,
                onValueChange = { vm.editStt(language = it) },
                label = { Text("Language (optional)") },
                supportingText = { Text("A code such as hi for Hindi or en for English. Leave empty to detect it.") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vm.sttUnsaved) {
                    Button(onClick = vm::saveStt) { Text("Save") }
                    Text("Not saved yet.", style = MaterialTheme.typography.bodySmall, color = colors.tertiary)
                } else {
                    SavedMark()
                }
            }
        }
        SectionCard("Voice") {
            SwitchRow("Speak replies", "Answers and questions are read aloud.", vm.speakReplies, vm::updateSpeakReplies)
            SwitchRow(
                "Keep the conversation going",
                "After each task it listens for your next request, so you don't need to open Kindly again. Stay quiet and it stops.",
                vm.conversation,
                vm::updateConversation,
            )
            SwitchRow(
                "Answer prompts by voice",
                "Say \"yes\" or \"no\" when it asks before sending or paying. Any voice nearby can answer, so turn this off in public.",
                vm.voiceConfirm,
                vm::updateVoiceConfirm,
            )
        }
        SectionCard("Controls over other apps") {
            SwitchRow(
                "Keep a button on screen",
                "Off, Kindly stays out of sight until you call it, then an orb appears at the bottom of the screen. On, a small round button also stays at the edge to tap when you want to talk.",
                vm.floatingButton,
                vm::updateFloatingButton,
            )
            Text(
                "Ways to call Kindly without the button: say \"Kindly\" (turn that on under Voice and speech), or tap the \"Talk to Kindly\" tile in quick settings. Tap the orb to cancel or stop.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    EnrolmentDialog(vm)
}

@Composable
private fun SafetySettings(vm: MainViewModel, onAskForCalls: () -> Unit) {
    val colors = MaterialTheme.colorScheme
        SectionCard("Safety controls") {
            Text("These switches take effect as soon as you change them.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            SwitchRow(
                "Dry run",
                "It says what it would do and touches nothing. Turn this off once you trust it.",
                vm.dryRun,
                vm::updateDryRun,
            )
            SwitchRow(
                "Lock settings",
                "Ask for your fingerprint or PIN before any change that gives it more room.",
                vm.protectSettings,
                vm::updateProtectSettings,
            )
            Column {
                Text("Daily request limit", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Stops a task that goes wrong from running up a bill. Used today: ${vm.usedToday} of ${vm.dailyLimit}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf(100, 300, 1000).forEach { limit ->
                        Choice(limit.toString(), vm.dailyLimit == limit) { vm.updateDailyLimit(limit) }
                    }
                }
            }
        }
}

@Composable
private fun CallSettings(vm: MainViewModel, onAskForCalls: () -> Unit) {
    val colors = MaterialTheme.colorScheme
        SectionCard("Phone calls") {
            SwitchRow(
                "Let Kindly place phone calls",
                "Say \"call Priya\". It finds the number in your contacts on this phone and asks you before every call. The number is never sent to the model.",
                vm.allowCalls,
            ) { on -> vm.updateAllowCalls(on) { if (on && !vm.callPermissions) onAskForCalls() } }
            if (vm.allowCalls && !vm.callPermissions) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "It still needs the Contacts and Phone permissions.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.tertiary,
                    )
                    Button(onClick = onAskForCalls) { Text("Allow") }
                }
            }
            Text(
                "Calls inside apps such as WhatsApp or Telegram need no switch: allow that app with Full help and ask.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
}

/** Things Kindly does at set times. */
@Composable
private fun RoutineSettings(vm: MainViewModel) {
    val colors = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("") }
    var days by remember { mutableStateOf(Routines.EVERY_DAY) }
    val parsed = Routines.parseTime(time)

    SectionCard("Your routines") {
        Text(
            "A routine is a request Kindly starts at a set time. It runs only when the phone is unlocked, waits if you are busy, " +
                "and every step still follows your app permissions and Allow prompts.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        if (vm.routines.isEmpty()) Text("None yet.", color = colors.onSurfaceVariant)
        vm.routines.forEach { routine ->
            Column(Modifier.fillMaxWidth().glass(radius = 16.dp, lifted = true).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(Routines.describe(routine).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge, color = Ember)
                        Text(routine.text, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                    }
                    TextButton(onClick = { vm.removeRoutine(routine) }) { Text("Delete", color = colors.error) }
                }
                SwitchRow("On", "", routine.enabled) { vm.setRoutineEnabled(routine, it) }
                SwitchRow("Ask before starting", "Off: it announces the routine and begins.", routine.askFirst) { vm.setRoutineAskFirst(routine, it) }
            }
        }
    }

    SectionCard("Add a routine") {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, label = { Text("What should it do?") },
            placeholder = { Text("Read my unread messages in WhatsApp") }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = time, onValueChange = { time = it }, label = { Text("At what time?") },
            placeholder = { Text("8:30") },
            supportingText = { Text(if (time.isBlank() || parsed != null) "24-hour clock, for example 8:30 or 18:00. It starts around that time." else "That isn't a time. Try 8:30 or 18:00.") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Every day", days == Routines.EVERY_DAY) { days = Routines.EVERY_DAY }
            Choice("Weekdays", days == Routines.WEEKDAYS) { days = Routines.WEEKDAYS }
            Choice("Weekends", days == Routines.WEEKENDS) { days = Routines.WEEKENDS }
        }
        Button(
            onClick = {
                parsed?.let { (hour, minute) -> vm.addRoutine(text, hour, minute, days) }
                text = ""
                time = ""
            },
            enabled = text.isNotBlank() && parsed != null,
        ) { Text("Add routine") }
    }
}

/** Who you are to Kindly: what to call you, how to speak, and the people and things it should know. */
@Composable
private fun ProfileSettings(vm: MainViewModel, onAskForCalls: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val me = vm.profile
    var name by remember(me.name) { mutableStateOf(me.name) }
    var callMe by remember(me.callMe) { mutableStateOf(me.callMe) }

    SectionCard("You") {
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = callMe, onValueChange = { callMe = it }, label = { Text("What should Kindly call you?") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (name != me.name || callMe != me.callMe) Button(onClick = { vm.saveIdentity(name, callMe) }) { Text("Save") } else SavedMark()
            Text(
                if (name != me.name || callMe != me.callMe) "Not saved yet." else if (me.displayName.isBlank()) "Tell Kindly your name, then tap Save." else "Saved as ${me.displayName}.",
                style = MaterialTheme.typography.bodySmall,
                color = if (name != me.name || callMe != me.callMe) colors.tertiary else colors.onSurfaceVariant,
            )
        }
        SwitchRow(
            "Let Kindly call me by name",
            "It will address you as \"${me.displayName.ifBlank { "your name" }}\". That one word is sent with each request. Your full name is sent only when a request needs it, such as signing a message.",
            me.useName,
            vm::updateUseName,
        )
    }

    SectionCard("How Kindly speaks to you") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tone.entries.forEach { tone -> Choice(tone.label, me.tone == tone) { vm.updateTone(tone) } }
        }
        Text("Answers in", style = MaterialTheme.typography.bodyLarge)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ReplyLanguage.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { language -> Choice(language.label, me.language == language) { vm.updateReplyLanguage(language) } }
                }
            }
        }
    }

    EntryList(
        vm, title = "People", kind = EntryKind.PERSON,
        intro = "Who you mean by \"my wife\" or \"mum\". Use the name exactly as it is saved in your contacts.",
        labelHint = "Who (wife, mum, boss)", valueHint = "Their name",
    )
    EntryList(
        vm, title = "Things to know", kind = EntryKind.THING,
        intro = "Places, preferences and anything else, such as \"home\" or \"usual coffee\".",
        labelHint = "What (home, work)", valueHint = "The detail",
    )

    SectionCard("How this is shared") {
        Text(
            "Your profile is stored encrypted on this phone. For each request, Kindly works out on the phone which entries that " +
                "request mentions and sends only those. Anything else has to be asked for by name, and every item shared is listed " +
                "in Activity. Entries marked Private are never sent at all; they are only used on the phone, for example to find a contact to call.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun EntryList(vm: MainViewModel, title: String, kind: EntryKind, intro: String, labelHint: String, valueHint: String) {
    val colors = MaterialTheme.colorScheme
    var label by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    val entries = vm.profile.entries.filter { it.kind == kind }

    SectionCard(title) {
        Text(intro, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (entries.isEmpty()) Text("Nothing yet.", color = colors.onSurfaceVariant)
        entries.forEach { entry ->
            Column(Modifier.fillMaxWidth().glass(radius = 16.dp, lifted = true).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (entry.label != "note") Text(entry.label.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge, color = Ember)
                        Text(entry.value, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                    }
                    TextButton(onClick = { vm.removeProfileEntry(entry) }) { Text("Delete", color = colors.error) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("Share when needed", !entry.private) { vm.setEntryPrivate(entry, false) }
                    Choice("Private", entry.private) { vm.setEntryPrivate(entry, true) }
                }
            }
        }
        OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text(labelHint) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(valueHint) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                vm.addProfileEntry(ProfileEntry(label.trim().lowercase().ifBlank { "note" }, value.trim(), kind))
                label = ""
                value = ""
            },
            enabled = value.isNotBlank(),
        ) { Text("Add") }
    }
}

@Composable
private fun PrivacySettings(vm: MainViewModel, onAskForCalls: () -> Unit) {
    val colors = MaterialTheme.colorScheme
        SectionCard("Protection") {
            Shield(
                ok = vm.dryRun,
                title = if (vm.dryRun) "Dry run is on" else "Acting for real",
                detail = if (vm.dryRun) "It only says what it would do." else "It taps and types in your allowed apps.",
            )
            Shield(
                ok = vm.protectSettings && vm.deviceSecure,
                title = when {
                    !vm.deviceSecure -> "No screen lock on this phone"
                    vm.protectSettings -> "Settings are locked"
                    else -> "Settings are not locked"
                },
                detail = when {
                    !vm.deviceSecure -> "Set a PIN or fingerprint so nobody else can widen what it may do."
                    vm.protectSettings -> "Giving it more room needs your fingerprint or PIN."
                    else -> "Anyone holding the unlocked phone can widen what it may do."
                },
            )
            Shield(true, "Private details are masked", "Card numbers and one-time codes are hidden before anything is sent. Passwords are never read.")
            Shield(true, "Stops when the phone locks", "It never acts behind the lock screen.")
            Shield(true, "Hidden from screenshots", "This app does not appear in screenshots, recordings or the recent-apps view.")
        }
        SectionCard("What leaves this phone") {
            Text(
                "While it works, the text on screen in your allowed apps goes to the model provider you chose, and " +
                    "nowhere else. Speech is turned into text by your phone's own speech service. The activity history " +
                    "stays on this phone. There are no accounts and no servers of ours.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
}

/** One line of the protection overview: a green tick when the protection is in force, a warning when it is not. */
@Composable
private fun Shield(ok: Boolean, title: String, detail: String) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = if (ok) "On" else "Needs attention",
            tint = if (ok) colors.secondary else colors.tertiary,
            modifier = Modifier.padding(top = 2.dp, end = 12.dp).size(20.dp),
        )
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
