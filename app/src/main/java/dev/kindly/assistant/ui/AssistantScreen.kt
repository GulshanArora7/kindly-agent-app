package dev.kindly.assistant.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import dev.kindly.assistant.device.BubbleMode
import dev.kindly.assistant.device.OrbPainter
import dev.kindly.assistant.device.VoiceLevel
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kindly.assistant.R
import dev.kindly.assistant.core.AgentState
import dev.kindly.assistant.core.AppPolicy
import dev.kindly.assistant.data.RunRecord
import dev.kindly.assistant.data.StepRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val NoState: StateFlow<AgentState> = MutableStateFlow(AgentState.Idle)
private val NoHearing: StateFlow<String?> = MutableStateFlow(null)

private val Soft = Mist

private data class SetupStep(val title: String, val detail: String, val done: Boolean, val action: String, val onAction: () -> Unit)

private enum class OrbMode { IDLE, LISTENING, WORKING }

@Composable
fun AssistantScreen(vm: MainViewModel, onOpenAccessibility: () -> Unit, onAskForMic: () -> Unit, onGoTo: (Tab) -> Unit) {
    val service by vm.service.collectAsState()
    val state by (service?.state ?: NoState).collectAsState()
    val hearing by (service?.hearing ?: NoHearing).collectAsState()
    val runs by vm.runs.collectAsState()

    AssistantContent(
        serviceOn = service != null,
        state = state,
        hearing = hearing,
        lastRun = runs.lastOrNull(),
        micGranted = vm.micGranted,
        modelReady = vm.modelReady,
        apps = vm.policies,
        dryRun = vm.dryRun,
        ownerName = vm.profile.displayName,
        onOpenAccessibility = onOpenAccessibility,
        onAskForMic = onAskForMic,
        onGoTo = onGoTo,
        onSend = vm::run,
        onTalk = vm::talk,
        onStop = vm::stop,
    )
}

/**
 * The home screen: one full-bleed canvas with the orb at its centre. Everything it shows is
 * passed in, so it can be previewed and screenshot-tested without a running service.
 */
@Composable
fun AssistantContent(
    serviceOn: Boolean,
    state: AgentState,
    hearing: String?,
    lastRun: RunRecord?,
    micGranted: Boolean,
    modelReady: Boolean,
    apps: List<AppPolicy>,
    dryRun: Boolean,
    ownerName: String = "",
    onOpenAccessibility: () -> Unit,
    onAskForMic: () -> Unit,
    onGoTo: (Tab) -> Unit,
    onSend: (String) -> Unit,
    onTalk: () -> Unit,
    onStop: () -> Unit,
) {
    val working = state is AgentState.Thinking || state is AgentState.Acting || state is AgentState.AwaitingConfirmation
    val mode = when {
        working -> OrbMode.WORKING
        hearing != null -> OrbMode.LISTENING
        else -> OrbMode.IDLE
    }
    val setup = listOf(
        SetupStep(
            "Turn on the assistant",
            "Switch on \"Kindly assistant\" in Accessibility settings. If the switch is greyed out, open this app's " +
                "App info, tap the three-dot menu and choose \"Allow restricted settings\".",
            serviceOn, "Open settings", onOpenAccessibility,
        ),
        SetupStep("Allow the microphone", "So you can talk to it.", micGranted, "Allow", onAskForMic),
        SetupStep("Choose a model", "Pick a provider and add your key.", modelReady, "Settings") { onGoTo(Tab.SETTINGS) },
        SetupStep("Allow an app", "It only works inside apps you add.", apps.isNotEmpty(), "Add app") { onGoTo(Tab.APPS) },
    )
    val ready = setup.all { it.done }
    val talk = { if (micGranted) onTalk() else onAskForMic() }

    Box(Modifier.fillMaxSize()) {
        Aurora(Modifier.fillMaxSize(), lively = mode != OrbMode.IDLE)

        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_mark), contentDescription = null, tint = Ember, modifier = Modifier.size(26.dp))
                Text("Kindly", fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, letterSpacing = (-0.4).sp, color = Color.White, modifier = Modifier.weight(1f).padding(start = 10.dp))
                if (ready) {
                    Row(Modifier.glass(radius = 50.dp, lifted = true).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Lamp(on = !dryRun)
                        Text(if (dryRun) "Dry run" else "Live", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }

            if (!ready) {
                Text("Almost there.", color = Color.White, fontFamily = Display, fontSize = 42.sp, lineHeight = 46.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp)
                Text("Four quick steps and it's ready.", color = Soft, style = MaterialTheme.typography.titleMedium)
                SetupCard(setup)
                Spacer(Modifier.weight(1f))
                return@Column
            }

            if (mode == OrbMode.IDLE) {
                Rise(order = 0) {
                    Column {
                        // The greeting is made on the phone; the name is not sent anywhere for it.
                        Text(
                            if (ownerName.isBlank()) "How can\nI help?" else "${partOfDay()},\n$ownerName.",
                            color = Color.White, fontFamily = Display, fontSize = 42.sp, lineHeight = 46.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (ownerName.isBlank()) "Ask for anything in your allowed apps." else "What shall we do?",
                            color = Soft, style = MaterialTheme.typography.titleMedium, fontFamily = Reading, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Orb(mode, onClick = talk)
                        Text("Tap, or say \"Kindly\"", color = Soft, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                Rise(order = 1) { Ideas(apps, onSend) }
                Rise(order = 2) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Reach(apps, Modifier.weight(1f).fillMaxHeight(), onOpen = { onGoTo(Tab.APPS) })
                        if (ownerName.isBlank()) {
                            Tile("Profile", "Tell Kindly your name", "So it can speak to you by name.", Modifier.weight(1.25f).fillMaxHeight()) { onGoTo(Tab.SETTINGS) }
                        } else {
                            Tile(
                                "Last request", lastRun?.request ?: "Nothing yet", lastRun?.outcome ?: "Your requests and every step appear in Activity.",
                                Modifier.weight(1.25f).fillMaxHeight(),
                            ) { onGoTo(Tab.ACTIVITY) }
                        }
                    }
                }
            } else {
                // While it listens or works, everything else steps aside: what it heard, the orb, and the steps so far.
                Session(mode, state, hearing, lastRun.takeIf { working }, onOrb = if (working) onStop else talk)
            }
            Composer(working = working, listening = mode == OrbMode.LISTENING, onSend = onSend, onTalk = talk, onStop = onStop)
            Spacer(Modifier.height(0.dp))
        }
    }
}

private fun partOfDay(): String = when (java.time.LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Hello"
}

// ---------------------------------------------------------------- the canvas

/** Slow drifting light behind everything. It speeds up while the assistant is listening or working. */
@Composable
private fun Aurora(modifier: Modifier, lively: Boolean) {
    val drift = rememberInfiniteTransition(label = "aurora")
    val a by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(if (lively) 4000 else 9000, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    val b by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(if (lively) 6000 else 13000, easing = LinearEasing), RepeatMode.Reverse), label = "b")
    Canvas(modifier) {
        fun glow(color: Color, x: Float, y: Float, radius: Float) {
            val centre = Offset(x, y)
            drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), centre, radius), radius, centre)
        }
        val w = size.width
        val h = size.height
        glow(Color(0xFF6D28D9).copy(alpha = 0.40f), w * (0.20f + 0.16f * a), h * (0.34f + 0.05f * b), w * 0.82f)
        glow(Color(0xFFFF3D81).copy(alpha = 0.22f), w * (0.86f - 0.20f * b), h * (0.44f + 0.06f * a), w * 0.70f)
        glow(Ember.copy(alpha = 0.26f), w * (0.50f + 0.12f * a), h * (0.68f - 0.05f * b), w * 0.66f)
    }
}

/**
 * The one control that matters: tap it to talk, tap it again to stop. It is the same orb that
 * appears over other apps: it drifts when idle, swells with your voice while listening, and is
 * circled by two arcs while working.
 */
@Composable
private fun Orb(mode: OrbMode, onClick: () -> Unit, size: Dp = 236.dp) {
    val still = LocalStill.current
    val painter = remember { OrbPainter() }
    val motion = rememberInfiniteTransition(label = "orb")
    val phase by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "phase")
    // How loud the voice is, eased so the orb swells instead of flickering.
    val level by produceState(0f, mode) {
        if (mode != OrbMode.LISTENING || still) {
            value = if (still && mode == OrbMode.LISTENING) 0.6f else 0f
            return@produceState
        }
        while (true) {
            withFrameNanos { }
            value += (VoiceLevel.now() - value) * 0.22f
        }
    }
    val drawn = when (mode) {
        OrbMode.LISTENING -> BubbleMode.LISTENING
        OrbMode.WORKING -> BubbleMode.WORKING
        OrbMode.IDLE -> BubbleMode.MESSAGE
    }
    val scale by animateFloatAsState(if (mode == OrbMode.IDLE) 1f else 1.08f, spring(dampingRatio = 0.5f, stiffness = 180f), label = "orb size")
    Box(
        Modifier.size(size).graphicsLayer {
            scaleX = scale
            scaleY = scale
        }.clip(CircleShape).press(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas {
                painter.draw(it.nativeCanvas, center.x, center.y, this.size.minDimension / 2, drawn, if (still) 0.18f else phase, level, density)
            }
        }
        if (mode == OrbMode.WORKING) {
            Icon(Icons.Filled.Close, contentDescription = "Stop", tint = Color(0xFF3B0D02), modifier = Modifier.size(34.dp))
        } else {
            Icon(
                painterResource(R.drawable.ic_mic),
                contentDescription = if (mode == OrbMode.LISTENING) "Stop listening" else "Talk",
                tint = Color(0xFF3B0D02),
                modifier = Modifier.size(34.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- while it listens or works

/**
 * One thing at a time: a label saying what is happening, the words in large type, the orb, and
 * a running list of what it has done. Shown instead of the home content, not on top of it.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Session(
    mode: OrbMode,
    state: AgentState,
    hearing: String?,
    run: RunRecord?,
    onOrb: () -> Unit,
) {
    val needsOk = state is AgentState.AwaitingConfirmation
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Lamp(on = true)
            Text(
                when {
                    mode == OrbMode.LISTENING -> "Listening"
                    needsOk -> "Needs your OK"
                    else -> "Working"
                },
                color = Ember,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        // The words change in place: the old line lifts away as the new one comes up.
        AnimatedContent(
            targetState = if (mode == OrbMode.LISTENING) hearing.orEmpty().ifBlank { "Go ahead, I'm listening." } else run?.request.orEmpty(),
            transitionSpec = { (fadeIn(tween(220)) + slideInVertically { it / 4 }) togetherWith (fadeOut(tween(140)) + slideOutVertically { -it / 4 }) },
            label = "words",
        ) { words ->
            Text(
                text = words,
                color = Color.White,
                fontFamily = Display,
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.6).sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Orb(mode, onClick = onOrb) }

    if (mode == OrbMode.WORKING) {
        Column(Modifier.fillMaxWidth().glass().animateContentSize(spring(dampingRatio = 0.8f, stiffness = 300f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("STEPS", style = MaterialTheme.typography.labelSmall, color = Ember, letterSpacing = 1.4.sp)
            run?.steps?.takeLast(4)?.forEach { step -> key(step) { Rise { StepLine(step) } } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Lamp(on = true)
                Text(
                    when (state) {
                        is AgentState.Acting -> state.what.replaceFirstChar { it.uppercase() }
                        is AgentState.AwaitingConfirmation -> "Look for the Allow / Cancel prompt on screen"
                        else -> "Thinking about the next step…"
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- steps

@Composable
fun StepLine(step: StepRecord) {
    val colors = MaterialTheme.colorScheme
    val ok = step.result.startsWith("ok")
    val planned = step.result == "dry run"
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = when {
                ok -> Icons.Filled.Check
                planned -> Icons.Filled.Info
                else -> Icons.Filled.Close
            },
            contentDescription = when {
                ok -> "Done"
                planned -> "Planned"
                else -> "Not done"
            },
            tint = when {
                ok -> colors.secondary
                planned -> colors.tertiary
                else -> colors.error
            },
            modifier = Modifier.padding(end = 8.dp).size(16.dp),
        )
        Text(
            text = step.what.replaceFirstChar { it.uppercase() } + if (ok || planned) "" else " · ${step.result}",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // What the safety gate decided for this step.
        if (step.verdict.isNotBlank()) {
            Text(
                step.verdict,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = when (step.verdict) {
                    "Allowed" -> colors.onSurfaceVariant
                    "You approved" -> Ember
                    else -> colors.error
                },
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- things to try, and the two tiles

/** A row of ready-made requests built from the owner's own allowed apps. Tapping one runs it. */
@Composable
private fun Ideas(apps: List<AppPolicy>, onSend: (String) -> Unit) {
    val ideas = apps.take(3).map { "Open ${it.label}" } + "What's on my screen?"
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ideas.forEach { idea ->
            Row(
                Modifier.glass(radius = 50.dp, lifted = true).press { onSend(idea) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Ember))
                Text(idea, color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
            }
        }
    }
}

/** How many apps Kindly may work in, as one large number with their icons. */
@Composable
private fun Reach(apps: List<AppPolicy>, modifier: Modifier, onOpen: () -> Unit) {
    Column(modifier.glass().press(onClick = onOpen).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("WITHIN REACH", style = MaterialTheme.typography.labelSmall, color = Ember, letterSpacing = 1.4.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${apps.size}", color = Color.White, fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 40.sp, lineHeight = 42.sp, letterSpacing = (-1).sp)
            Text(if (apps.size == 1) "app" else "apps", color = Soft, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 6.dp, bottom = 7.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            apps.take(4).forEach { AppIcon(it.pkg, it.label, 30.dp) }
        }
    }
}

/** A glass tile with a small label, one strong line and a quiet one. */
@Composable
private fun Tile(label: String, title: String, detail: String, modifier: Modifier, onOpen: () -> Unit) {
    Column(modifier.glass().press(onClick = onOpen).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = Ember, letterSpacing = 1.4.sp)
        Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(detail, color = Soft, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- the main action

/** The wide pill: tap to speak. The round button beside it switches to typing. */
@Composable
private fun Composer(working: Boolean, listening: Boolean, onSend: (String) -> Unit, onTalk: () -> Unit, onStop: () -> Unit) {
    var typing by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    val send = {
        if (text.isNotBlank()) {
            onSend(text.trim())
            text = ""
            typing = false
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (typing && !working) {
            Row(Modifier.weight(1f).height(62.dp).glass(radius = 50.dp, lifted = true).padding(start = 22.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text("Type what you need", color = Soft, style = MaterialTheme.typography.bodyLarge)
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                        cursorBrush = SolidColor(Ember),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(Modifier.size(46.dp).clip(CircleShape).background(Ember).clickable(onClick = send), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        } else {
            Row(
                Modifier.weight(1f).height(62.dp).clip(RoundedCornerShape(50)).background(Ember).clickable(onClick = if (working) onStop else onTalk).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFFD2440A)), contentAlignment = Alignment.Center) {
                    if (working) Icon(Icons.Filled.Close, contentDescription = null, tint = Color.White)
                    else Icon(painterResource(R.drawable.ic_mic), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Text(
                    when {
                        working -> "Stop"
                        listening -> "Listening… tap to cancel"
                        else -> "Tap to speak"
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(start = 14.dp),
                )
                listOf(0.35f, 0.65f, 1f).forEach { alpha ->
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = alpha),
                        modifier = Modifier.width(13.dp).size(22.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
            }
        }
        GlassDot(size = 62.dp, modifier = Modifier.clip(CircleShape).clickable { typing = !typing }) {
            if (typing) Icon(painterResource(R.drawable.ic_mic), contentDescription = "Speak instead", tint = Color.White, modifier = Modifier.size(22.dp))
            else Icon(Icons.Filled.Edit, contentDescription = "Type instead", tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

// ---------------------------------------------------------------- first run

@Composable
private fun SetupCard(steps: List<SetupStep>) {
    val done = steps.count { it.done }
    val next = steps.firstOrNull { !it.done }
    Box(Modifier.fillMaxWidth().glass()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Get ready", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("$done of ${steps.size}", style = MaterialTheme.typography.labelLarge, color = Soft)
            }
            LinearProgressIndicator(
                progress = { done / steps.size.toFloat() },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                color = Ember,
                trackColor = Color.White.copy(alpha = 0.14f),
                drawStopIndicator = {},
            )
            steps.forEach { step ->
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        if (step.done) Icons.Filled.CheckCircle else Icons.Filled.Info,
                        contentDescription = if (step.done) "Done" else "To do",
                        tint = if (step.done) Ember else Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.padding(top = 2.dp, end = 12.dp).size(20.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            step.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = if (step.done) Soft else Color.White,
                        )
                        // Only the next step is spelled out, so there is one clear thing to do.
                        if (step === next) {
                            Text(step.detail, style = MaterialTheme.typography.bodySmall, color = Soft)
                            Button(onClick = step.onAction, modifier = Modifier.padding(top = 10.dp)) { Text(step.action) }
                        }
                    }
                }
            }
        }
    }
}
