package dev.undertone.ui

import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal val Signal = Color(0xFFD9F6A7)
private val Deep = Color(0xFF202A23)
private val Dark = darkColorScheme(
    primary = Signal, onPrimary = Color(0xFF192708), primaryContainer = Color(0xFF2F4020), onPrimaryContainer = Signal,
    background = Color(0xFF121512), onBackground = Color(0xFFE8EBE2), surface = Color(0xFF121512),
    onSurface = Color(0xFFE8EBE2), onSurfaceVariant = Color(0xFFB9C1B4),
    surfaceContainer = Color(0xFF1D231D), surfaceContainerHigh = Color(0xFF252D25),
    secondaryContainer = Color(0xFF2D3A2D), onSecondaryContainer = Color(0xFFDCE9D7), outlineVariant = Color(0xFF3B463B)
)
private val Light = lightColorScheme(
    primary = Color(0xFF425B23), onPrimary = Color.White, primaryContainer = Color(0xFFDFEBCB),
    onPrimaryContainer = Color(0xFF20330D), background = Color(0xFFF7F7EE), onBackground = Color(0xFF20251C),
    surface = Color(0xFFF7F7EE), onSurface = Color(0xFF20251C), onSurfaceVariant = Color(0xFF515B4A),
    surfaceContainer = Color(0xFFEBEEE3), surfaceContainerHigh = Color(0xFFE5EBDD),
    secondaryContainer = Color(0xFFE0EBDC), onSecondaryContainer = Color(0xFF233522), outlineVariant = Color(0xFFCED6C7)
)

@Composable internal fun UndertoneTheme(appearance: String, content: @Composable () -> Unit) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val scheme = when (appearance) {
        "Light" -> Light
        "Dark" -> Dark
        "AMOLED" -> Dark.copy(background = Color.Black, surface = Color.Black)
        else -> if (systemDark) Dark else Light
    }
    val window = (LocalContext.current as? android.app.Activity)?.window
    val view = LocalView.current
    SideEffect {
        if (window != null) {
            val bars = androidx.core.view.WindowCompat.getInsetsController(window, view)
            val light = scheme.background.luminance() > 0.5f
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable internal fun Cover(raw: String, modifier: Modifier = Modifier, radius: Int = 12) {
    val model = remember(raw) { if (raw.startsWith("/")) File(raw) else raw.takeIf { it.startsWith("https://") } }
    Box(modifier.clip(RoundedCornerShape(radius.dp)).background(Deep), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            val width = size.minDimension
            repeat(5) { ring ->
                drawCircle(Signal.copy(alpha = 0.09f + ring * 0.015f), width * (0.15f + 0.071f * ring),
                    style = Stroke(maxOf(1f, width * 0.007f)))
            }
            drawCircle(Signal.copy(alpha = 0.7f), width * 0.037f)
        }
        if (model != null) AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable internal fun SignalOrb(
    active: Boolean,
    processing: Boolean,
    level: Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reduced = remember {
        (Build.VERSION.SDK_INT >= 26 && !android.animation.ValueAnimator.areAnimatorsEnabled()) ||
            AndroidSettings.Global.getFloat(context.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val phase = if ((active || processing) && !reduced) {
        val transition = rememberInfiniteTransition(label = "Signal")
        transition.animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(2300, easing = LinearEasing)), label = "Signal phase").value
    } else 0f
    val amplitude = if (active && !reduced) level.coerceIn(0f, 1f) else 0f
    Canvas(modifier.clearAndSetSemantics {}) {
        val scale = size.minDimension
        val center = this.center
        val radius = scale * 0.36f
        drawCircle(Color(0xFF263428), radius * (0.92f + 0.09f * amplitude), center)
        repeat(3) { band ->
            drawCircle(Signal.copy(alpha = 0.17f - band * 0.038f), radius + scale * (0.035f + band * 0.052f), center,
                style = Stroke(1.dp.toPx()))
        }
        repeat(48) { index ->
            val angle = index * 2 * PI / 48
            val beat = ((sin(angle * 3 + phase) + 1) * 0.5).toFloat()
            val start = radius + scale * 0.106f
            val end = start + scale * if (index % 4 == 0) 0.024f + amplitude * beat * 0.04f else 0.01f
            val x = cos(angle).toFloat()
            val y = sin(angle).toFloat()
            drawLine(Signal.copy(alpha = if (index % 4 == 0) 0.5f else 0.23f),
                center + Offset(x * start, y * start), center + Offset(x * end, y * end), 1.dp.toPx())
        }
        repeat(9) { index ->
            val weight = 1 - abs(index - 4) * 0.16f
            val oscillation = ((sin(index * 1.4 + phase) + 1) * 0.5).toFloat()
            val height = scale * (0.055f + 0.14f * weight + amplitude * oscillation * 0.16f +
                if (processing) oscillation * 0.045f else 0f)
            val x = center.x + (index - 4) * scale * 0.048f
            drawLine(Signal, Offset(x, center.y - height / 2), Offset(x, center.y + height / 2),
                scale * 0.017f, StrokeCap.Round)
        }
    }
}

@Composable internal fun SectionHeading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable internal fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun TrackLabel(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle.ifBlank { "Unknown artist" }, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun timeLabel(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
