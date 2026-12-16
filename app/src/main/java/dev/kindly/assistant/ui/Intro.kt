package dev.kindly.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kindly.assistant.R

private class IntroPage(val icon: ImageVector?, val eyebrow: String, val title: String, val body: String)

private val Pages = listOf(
    IntroPage(
        icon = null,
        eyebrow = "Welcome to Kindly",
        title = "Say it.\nIt gets done.",
        body = "Kindly works your phone for you. Ask out loud and it opens the app, taps, scrolls and types.",
    ),
    IntroPage(
        icon = Icons.Filled.Lock,
        eyebrow = "Your rules",
        title = "Only where\nyou allow.",
        body = "It can see and touch only the apps you add, and only as much as you choose for each one. Everything else stays private.",
    ),
    IntroPage(
        icon = Icons.Filled.CheckCircle,
        eyebrow = "You stay in charge",
        title = "It asks before\nanything big.",
        body = "Sending, paying and deleting wait for your OK. It starts in dry run, where it only tells you what it would do.",
    ),
    IntroPage(
        icon = Icons.Filled.Person,
        eyebrow = "Make it yours",
        title = "What should\nI call you?",
        body = "Kindly greets you by name and learns who you mean by \"my wife\" or \"home\". This stays on your phone, and only what a request needs is ever shared.",
    ),
)

/** The welcome pages shown once, before the app itself: what Kindly is, and why it is safe to switch on. */
@Composable
fun Intro(onDone: (String) -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    val page = Pages[index]
    val last = index == Pages.lastIndex

    Box(Modifier.fillMaxSize()) {
        Backdrop()
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Kindly", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.weight(1f))
                if (!last) TextButton(onClick = { onDone("") }) { Text("Skip", color = Mist) }
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Emblem(page.icon) }

            Text(page.eyebrow, style = MaterialTheme.typography.labelLarge, color = Ember, fontWeight = FontWeight.SemiBold)
            Text(
                page.title,
                color = Color.White,
                fontSize = 44.sp,
                lineHeight = 48.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-1).sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(page.body, style = MaterialTheme.typography.bodyLarge, color = Mist, modifier = Modifier.padding(top = 14.dp))
            if (last) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Your name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }

            Row(Modifier.padding(top = 28.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pages.indices.forEach { i ->
                    Box(
                        Modifier
                            .height(6.dp)
                            .width(if (i == index) 26.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (i == index) Ember else Color.White.copy(alpha = 0.22f))
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Ember)
                    .clickable { if (last) onDone(name) else index++ }
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (last) "Get started" else "Continue",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                listOf(0.35f, 0.65f, 1f).forEach { alpha ->
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = alpha),
                        modifier = Modifier.width(13.dp).size(22.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** A still version of the orb with the page's symbol in it. */
@Composable
private fun Emblem(icon: ImageVector?) {
    Box(Modifier.size(220.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.05f)), contentAlignment = Alignment.Center) {
        Box(Modifier.size(168.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFFA5F3FC), Color(0xFF8B5CF6), Color(0xFF3B1D8F)))),
                contentAlignment = Alignment.Center,
            ) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
                } else {
                    Icon(painterResource(R.drawable.ic_mark), contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                }
            }
        }
    }
}
