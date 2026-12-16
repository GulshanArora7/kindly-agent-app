package dev.kindly.assistant.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dev.kindly.assistant.R

enum class Tab(val label: String) { ASSISTANT("Assistant"), APPS("Apps"), ACTIVITY("Activity"), SETTINGS("Settings") }

class MainActivity : FragmentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val askForMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refresh()
    }

    private val askForCalls = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keeps the key, the allowed list and the history out of screenshots, screen recordings
        // and the recent-apps preview.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            KindlyTheme {
                val pending = viewModel.pendingAuth
                LaunchedEffect(pending) { if (pending != null) askForScreenLock(pending.reason) }
                App(
                    vm = viewModel,
                    onOpenAccessibility = {
                        // NEW_TASK opens the phone's Settings as its own app, not stacked inside Kindly's screen.
                        startActivity(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    onAskForMic = { askForMic.launch(Manifest.permission.RECORD_AUDIO) },
                    onAskForCalls = { askForCalls.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    /** Fingerprint, face, or the phone's PIN, pattern or password. */
    private fun askForScreenLock(reason: String) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = viewModel.authSucceeded()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = viewModel.authCancelled()
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Confirm it's you")
            .setSubtitle(reason)
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        runCatching { BiometricPrompt(this, ContextCompat.getMainExecutor(this), callback).authenticate(info) }
            .onFailure { viewModel.authCancelled() }
    }
}

@Composable
private fun App(vm: MainViewModel, onOpenAccessibility: () -> Unit, onAskForMic: () -> Unit, onAskForCalls: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.ASSISTANT) }

    if (!vm.introSeen) {
        Intro(onDone = { vm.finishIntro(it) })
        return
    }
    Box(Modifier.fillMaxSize()) {
        Backdrop()
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = { Dock(tab, onSelect = { tab = it }) },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding(),
            ) {
                // Moving right in the dock slides the next screen in from the right, and back again.
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val forward = targetState.ordinal > initialState.ordinal
                        (fadeIn(tween(240)) + slideInHorizontally(tween(320)) { if (forward) it / 6 else -it / 6 }) togetherWith
                            (fadeOut(tween(160)) + slideOutHorizontally(tween(320)) { if (forward) -it / 6 else it / 6 })
                    },
                    label = "tab",
                ) { shown ->
                    when (shown) {
                        Tab.ASSISTANT -> AssistantScreen(vm, onOpenAccessibility, onAskForMic, onGoTo = { tab = it })
                        Tab.APPS -> AppsScreen(vm)
                        Tab.ACTIVITY -> ActivityScreen(vm)
                        Tab.SETTINGS -> SettingsScreen(vm, onAskForCalls)
                    }
                }
            }
        }
    }
}

/** The dock: a glass tray of four labelled icons. The current one sits on a raised pane. */
@Composable
fun Dock(selected: Tab, onSelect: (Tab) -> Unit) {
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 12.dp, top = 6.dp)) {
        Row(Modifier.fillMaxWidth().glass(radius = 26.dp).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Tab.entries.forEach { item ->
                val active = item == selected
                val tint by animateColorAsState(if (active) Color.White else Mist, tween(220), label = "dock tint")
                Column(
                    Modifier
                        .weight(1f)
                        .then(if (active) Modifier.glass(radius = 20.dp, lifted = true) else Modifier.clip(RoundedCornerShape(20.dp)))
                        .press { onSelect(item) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (item) {
                        Tab.ASSISTANT -> Icon(painterResource(R.drawable.ic_mark), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        Tab.APPS -> Icon(Icons.Filled.Lock, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        Tab.ACTIVITY -> Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        Tab.SETTINGS -> Icon(Icons.Filled.Settings, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    }
                    Text(item.label, color = tint, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
