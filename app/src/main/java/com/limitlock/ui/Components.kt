package com.limitlock.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.limitlock.R

/** An installed app as the UI shows it. [icon] is null in previews and tests. */
data class AppInfo(val pkg: String, val label: String, val icon: ImageBitmap?)

@Composable
fun Wordmark() {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(p.ink),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_stat), null, tint = p.bg, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text("LimitLock", style = MaterialTheme.typography.titleMedium, color = p.ink)
    }
}

private val avatarTints = listOf(
    Color(0xFF5B7A9A), Color(0xFF9A6B5B), Color(0xFF6B8F71), Color(0xFF8A6F9E), Color(0xFFA0844F),
)

@Composable
fun AppIcon(app: AppInfo?, size: Dp = 42.dp, fallbackLabel: String = "?") {
    val icon = app?.icon
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(size))
    } else {
        val label = app?.label ?: fallbackLabel
        val tint = avatarTints[(label.hashCode() and 0x7fffffff) % avatarTints.size]
        Box(
            Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(tint),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.take(1).uppercase(), color = Color.White,
                fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.42f).sp,
            )
        }
    }
}

@Composable
fun LevelDot(level: Int, size: Dp = 7.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(LocalPalette.current.level(level)))
}

@Composable
fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 10.dp, start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = p.muted, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onAction)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, null, tint = p.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(action, style = MaterialTheme.typography.labelLarge, color = p.accent)
            }
        }
    }
}

/** Rounded corners only on the outside of a grouped list. */
fun groupShape(index: Int, count: Int, r: Dp = 20.dp): Shape = when {
    count == 1 -> RoundedCornerShape(r)
    index == 0 -> RoundedCornerShape(topStart = r, topEnd = r)
    index == count - 1 -> RoundedCornerShape(bottomStart = r, bottomEnd = r)
    else -> RoundedCornerShape(0.dp)
}

@Composable
fun Hairline(startInset: Dp = 0.dp) {
    Box(Modifier.fillMaxWidth().padding(start = startInset).height(1.dp).background(LocalPalette.current.line))
}

/** A slim progress line. Fills past 100% are capped and shown in [over] colour. */
@Composable
fun Meter(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val p = LocalPalette.current
    Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(p.track)) {
        if (fraction > 0f) Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight()
                .clip(RoundedCornerShape(50)).background(color)
        )
    }
}

/** "1h 47m" with large digits and small units. */
fun bigDuration(ms: Long, digits: TextUnit, units: TextUnit, unitColor: Color): AnnotatedString {
    val total = (ms.coerceAtLeast(0) / 60_000).toInt()
    val h = total / 60
    val m = total % 60
    return buildAnnotatedString {
        fun part(n: Int, u: String) {
            withStyle(SpanStyle(fontSize = digits)) { append(n.toString()) }
            withStyle(SpanStyle(fontSize = units, color = unitColor)) { append(u) }
        }
        if (h > 0) { part(h, "h"); if (m > 0) { append(" "); part(m, "m") } }
        else part(m, "m")
    }
}
