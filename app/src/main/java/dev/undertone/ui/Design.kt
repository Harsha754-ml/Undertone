package dev.undertone.ui

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.undertone.data.Preferences
import java.io.File

internal val Ink = Color(0xFF1C2722)
internal val Mist = Color(0xFFDCECCF)
internal val LocalMotion = staticCompositionLocalOf { true }
private val LocalArtwork = staticCompositionLocalOf { true }

private val Dark = darkColorScheme(
    primary = Mist, onPrimary = Color(0xFF23321F), primaryContainer = Color(0xFF344532), onPrimaryContainer = Mist,
    background = Color(0xFF151916), onBackground = Color(0xFFE5E9E0), surface = Color(0xFF151916),
    onSurface = Color(0xFFE5E9E0), onSurfaceVariant = Color(0xFFBAC4B9),
    surfaceContainerLow = Color(0xFF1A201C), surfaceContainer = Color(0xFF202722), surfaceContainerHigh = Color(0xFF29322C),
    secondaryContainer = Color(0xFF36443A), onSecondaryContainer = Color(0xFFE1EEE1),
    outline = Color(0xFF87958A), outlineVariant = Color(0xFF39463D)
)

private val Light = lightColorScheme(
    primary = Color(0xFF344F3D), onPrimary = Color.White, primaryContainer = Color(0xFFDCE9D9),
    onPrimaryContainer = Color(0xFF203728), background = Color(0xFFF8F7F2), onBackground = Color(0xFF202720),
    surface = Color(0xFFF8F7F2), onSurface = Color(0xFF202720), onSurfaceVariant = Color(0xFF505D52),
    surfaceContainerLow = Color(0xFFF2F2E9), surfaceContainer = Color(0xFFEDEFE6),
    surfaceContainerHigh = Color(0xFFE7EBE1), secondaryContainer = Color(0xFFDDE8DB),
    onSecondaryContainer = Color(0xFF243B2C), outline = Color(0xFF69786B), outlineVariant = Color(0xFFCCD4C8)
)

private val UndertoneType = Typography().let {
    it.copy(
        displaySmall = it.displaySmall.copy(fontFamily = FontFamily.Serif, letterSpacing = (-1.1).sp),
        headlineMedium = it.headlineMedium.copy(fontFamily = FontFamily.Serif, letterSpacing = (-0.45).sp)
    )
}

@Composable internal fun UndertoneTheme(prefs: Preferences, content: @Composable () -> Unit) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val dark = when (prefs.appearance) { "Light" -> false; "Dark", "AMOLED" -> true; else -> systemDark }
    val context = LocalContext.current
    val base = if (dark) Dark else Light
    val accent = when (prefs.accent) {
        "Copper" -> if (dark) base.copy(primary = Color(0xFFF2C1A9), onPrimary = Color(0xFF44281B))
            else base.copy(primary = Color(0xFF8D462C), onPrimary = Color.White)
        "Slate" -> if (dark) base.copy(primary = Color(0xFFBDDBEB), onPrimary = Color(0xFF163340))
            else base.copy(primary = Color(0xFF285B72), onPrimary = Color.White)
        "Wallpaper" -> if (Build.VERSION.SDK_INT >= 31) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else base
        else -> base
    }
    val scheme = if (prefs.appearance == "AMOLED") accent.copy(surface = Color.Black, background = Color.Black) else accent
    val window = LocalActivity.current?.window
    val view = LocalView.current
    SideEffect {
        if (window != null) {
            val bars = androidx.core.view.WindowCompat.getInsetsController(window, view)
            val light = scheme.background.luminance() > 0.5f
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
    }
    CompositionLocalProvider(LocalArtwork provides prefs.artwork, LocalMotion provides prefs.motion) {
        MaterialTheme(colorScheme = scheme, typography = UndertoneType, content = content)
    }
}

@Composable internal fun Cover(raw: String, modifier: Modifier = Modifier, radius: Int = 10) {
    val visible = LocalArtwork.current
    val model = remember(raw, visible) {
        if (!visible) null else if (raw.startsWith("/")) File(raw) else raw.takeIf { it.startsWith("https://") }
    }
    val fill = MaterialTheme.colorScheme.surfaceContainerHigh
    val line = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Box(modifier.clip(RoundedCornerShape(radius.dp)).background(fill), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            val width = size.minDimension
            drawCircle(line, width * 0.32f, style = Stroke(width * 0.015f))
            drawCircle(line, width * 0.20f, style = Stroke(width * 0.015f))
            drawCircle(line, width * 0.045f)
        }
        if (model != null) AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable internal fun SectionHeading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (!subtitle.isNullOrBlank()) Detail(subtitle)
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

internal fun trackCount(count: Int): String = if (count == 1) "1 track" else "$count tracks"
