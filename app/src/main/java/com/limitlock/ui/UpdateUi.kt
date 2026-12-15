package com.limitlock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What the home screen shows about a new version. [progress] is 0..1 while downloading. */
data class UpdateUi(val version: String, val summary: String, val progress: Float? = null)

@Composable
fun UpdateBanner(u: UpdateUi, onClick: () -> Unit) {
    val p = LocalPalette.current
    val busy = u.progress != null
    Row(
        Modifier.padding(bottom = 20.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.surface)
            .clickable(enabled = !busy, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(p.accent))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("LimitLock ${u.version} is out", style = MaterialTheme.typography.titleSmall, color = p.ink)
            if (u.summary.isNotBlank()) Text(
                u.summary, style = MaterialTheme.typography.bodySmall, color = p.muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(if (busy) p.track else p.ink)
                .padding(horizontal = 16.dp, vertical = 9.dp),
        ) {
            Text(
                if (busy) "${((u.progress ?: 0f) * 100).toInt()}%" else "Update",
                style = MaterialTheme.typography.labelLarge, color = if (busy) p.ink else p.bg,
            )
        }
    }
}
