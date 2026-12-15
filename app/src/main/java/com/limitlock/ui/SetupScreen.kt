package com.limitlock.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.limitlock.core.PermState

/** Phone brands known to kill background apps unless "Autostart" is allowed. */
fun aggressiveOem(manufacturer: String = Build.MANUFACTURER): String? {
    val m = manufacturer.lowercase()
    val known = listOf("xiaomi", "redmi", "poco", "oppo", "vivo", "realme", "oneplus", "iqoo",
        "huawei", "honor", "tecno", "infinix", "itel", "asus", "meizu")
    return known.firstOrNull { m.contains(it) }?.replaceFirstChar { it.uppercase() }
}

@Composable
fun SetupScreen(
    perms: PermState,
    oem: String?,
    onFix: (String) -> Unit,
    onDone: () -> Unit,
) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().background(p.bg).systemBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Wordmark()
        Spacer(Modifier.height(36.dp))
        Text("Switch on a few things", style = MaterialTheme.typography.headlineLarge, color = p.ink)
        Spacer(Modifier.height(10.dp))
        Text(
            "Android keeps these off for every new app. Each button opens the right settings page; turn it on there and come back.",
            style = MaterialTheme.typography.bodyLarge, color = p.muted,
        )
        Spacer(Modifier.height(28.dp))

        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
            Step(1, "Usage access", "Your time in each app before today's tracking started. Required.", perms.usage) { onFix("usage") }
            Hairline(64.dp)
            Step(2, "Accessibility: LimitLock", "Sees the moment an app opens and closes it instantly. Required for blocking and focus.", perms.guard) { onFix("guard") }
            Hairline(64.dp)
            Step(3, "Notifications", "Reminders before and after a limit.", perms.notif) { onFix("notif") }
            Hairline(64.dp)
            Step(4, "Unrestricted battery", "Stops Android from pausing the timer.", perms.battery) { onFix("battery") }
            if (oem != null) {
                Hairline(64.dp)
                Step(5, "Autostart on $oem", "$oem phones stop background apps unless Autostart is on. Look in App info, then Autostart or Battery.", null, "Open") { onFix("appinfo") }
            }
        }

        if (!perms.guard) Column(
            Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.track).padding(16.dp),
        ) {
            Text("Accessibility switch greyed out?", style = MaterialTheme.typography.titleSmall, color = p.ink)
            Text(
                "Android blocks it for apps installed from a file. Open App info, tap ⋮ at the top right, choose \"Allow restricted settings\", then come back and tap Allow on step 2.",
                style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )
            OutlinedButton(
                onClick = { onFix("appinfo") },
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, p.line),
            ) { Text("Open App info", style = MaterialTheme.typography.labelLarge, color = p.ink) }
        }

        Spacer(Modifier.weight(1f).heightIn(min = 32.dp))
        Button(
            onClick = onDone,
            enabled = perms.usage && perms.guard,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = p.ink, contentColor = p.bg,
                disabledContainerColor = p.track, disabledContentColor = p.muted,
            ),
        ) { Text("Continue", style = MaterialTheme.typography.labelLarge) }
        Text(
            if (perms.usage && perms.guard) "You can change any of these later in Android settings."
            else "Steps 1 and 2 are the ones LimitLock can't work without.",
            style = MaterialTheme.typography.bodySmall, color = p.muted, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }
}

/** [done] null means Android can't tell us (e.g. OEM autostart). */
@Composable
private fun Step(n: Int, title: String, body: String, done: Boolean?, action: String = "Allow", onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(32.dp).clip(CircleShape)
                .background(if (done == true) p.accent else p.bg)
                .border(1.dp, if (done == true) p.accent else p.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (done == true) Icon(Icons.Filled.Check, null, tint = p.onAccent, modifier = Modifier.size(18.dp))
            else Text("$n", style = MaterialTheme.typography.labelLarge, color = p.ink)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = p.ink)
            Text(body, style = MaterialTheme.typography.bodySmall, color = p.muted)
        }
        Spacer(Modifier.width(12.dp))
        if (done == true) Text("On", style = MaterialTheme.typography.labelLarge, color = p.accent)
        else OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, p.line),
        ) { Text(action, style = MaterialTheme.typography.labelLarge, color = p.ink) }
    }
}
