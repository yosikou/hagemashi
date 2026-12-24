package com.yosikou.hagemashi

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class AppTheme { SOFT, BRIGHT, STOIC }
internal val LocalAppTheme = androidx.compose.runtime.staticCompositionLocalOf { AppTheme.SOFT }

// Soft (default) and Bright follow the system's dark mode; Stoic is always dark.
internal fun themeColors(theme: AppTheme, dark: Boolean): ColorScheme = when (theme) {
    AppTheme.SOFT -> if (dark) darkColorScheme(primary = Color(0xFF8DD5B5), onPrimary = Color(0xFF003824), primaryContainer = Color(0xFF1F4D3B),
        onPrimaryContainer = Color(0xFFBFEFD6), secondary = Color(0xFFB4CCC1), secondaryContainer = Color(0xFF34493F), onSecondaryContainer = Color(0xFFD0E8DC),
        tertiary = Color(0xFF8DD5B5), background = Color(0xFF101714), surface = Color(0xFF101714), surfaceContainerLowest = Color(0xFF18211D),
        surfaceContainer = Color(0xFF1C2622), surfaceVariant = Color(0xFF2A3530), onSurface = Color(0xFFE0E8E3), onSurfaceVariant = Color(0xFFB9C7BF), outline = Color(0xFF3B4842))
        else lightColorScheme(primary = Color(0xFF2F7A5D), onPrimary = Color.White, primaryContainer = Color(0xFFD6EDE0), onPrimaryContainer = Color(0xFF0F2E22),
        secondary = Color(0xFF4E6B5E), secondaryContainer = Color(0xFFE3EFE8), onSecondaryContainer = Color(0xFF173126), tertiary = Color(0xFF2F7A5D),
        background = Color(0xFFF2F7F3), surface = Color(0xFFF2F7F3), surfaceContainerLowest = Color.White, surfaceContainer = Color(0xFFE8F1EB),
        surfaceVariant = Color(0xFFE3EFE8), onSurface = Color(0xFF1F2D27), onSurfaceVariant = Color(0xFF56675E), outline = Color(0xFFC3D3CA))
    AppTheme.BRIGHT -> if (dark) darkColorScheme(primary = Color(0xFFFFB59E), onPrimary = Color(0xFF5D1800), primaryContainer = Color(0xFF7D2D16),
        onPrimaryContainer = Color(0xFFFFDBCF), secondary = Color(0xFFFFB870), secondaryContainer = Color(0xFF5C3A12), onSecondaryContainer = Color(0xFFFFDDB8),
        tertiary = Color(0xFFFFB870), background = Color(0xFF1A1110), surface = Color(0xFF1A1110), surfaceContainerLowest = Color(0xFF261A17),
        surfaceContainer = Color(0xFF2C1F1C), surfaceVariant = Color(0xFF3A2A26), onSurface = Color(0xFFF1DFDA), onSurfaceVariant = Color(0xFFD8C2BC), outline = Color(0xFF53433F))
        else lightColorScheme(primary = Color(0xFFC4462A), onPrimary = Color.White, primaryContainer = Color(0xFFFFDBCF), onPrimaryContainer = Color(0xFF3A0B00),
        secondary = Color(0xFF8A4F14), secondaryContainer = Color(0xFFFCE3D8), onSecondaryContainer = Color(0xFF3A1E00), tertiary = Color(0xFFF39A3A),
        background = Color(0xFFFFF7F2), surface = Color(0xFFFFF7F2), surfaceContainerLowest = Color.White, surfaceContainer = Color(0xFFFCEDE6),
        surfaceVariant = Color(0xFFFCE3D8), onSurface = Color(0xFF2A1E1A), onSurfaceVariant = Color(0xFF6B5850), outline = Color(0xFFE6C9BE))
    AppTheme.STOIC -> darkColorScheme(primary = Color(0xFFC6F432), onPrimary = Color(0xFF0E1114), primaryContainer = Color(0xFF2E3A10),
        onPrimaryContainer = Color(0xFFE2FF8A), secondary = Color(0xFF3FD6E8), onSecondary = Color(0xFF0E1114), secondaryContainer = Color(0xFF0F3A40),
        onSecondaryContainer = Color(0xFFA6EEF7), tertiary = Color(0xFF3FD6E8), background = Color(0xFF0E1114), surface = Color(0xFF0E1114),
        surfaceContainerLowest = Color(0xFF171B20), surfaceContainer = Color(0xFF1C2229), surfaceVariant = Color(0xFF232931),
        onSurface = Color(0xFFEEF1F4), onSurfaceVariant = Color(0xFF9AA4AE), outline = Color(0xFF2A3038))
}
internal fun themeIsDark(theme: AppTheme, systemDark: Boolean): Boolean = theme == AppTheme.STOIC || systemDark

// Shared hierarchy: 20dp page margins, 16dp card padding/gaps, 12dp within cards.
@Composable internal fun HagemashiTheme(theme: AppTheme = AppTheme.SOFT, content: @Composable () -> Unit) {
    val colors = themeColors(theme, isSystemInDarkTheme())
    androidx.compose.runtime.CompositionLocalProvider(LocalAppTheme provides theme) {
    MaterialTheme(colorScheme = colors, typography = Typography(
        headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
        headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
        headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
        titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium),
        titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 28.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
        labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    ), content = content)
    }
}
/** Matches system bar icons to the app theme, which can be dark while the device is in light mode. */
@Composable internal fun SystemBarAppearance() {
    val activity = androidx.activity.compose.LocalActivity.current as? ComponentActivity ?: return
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    LaunchedEffect(activity, dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
            // Same translucent scrims as the library defaults, used behind three-button navigation.
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF),
                android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)) { dark })
    }
}

internal fun cardRadius(theme: AppTheme) = if (theme == AppTheme.STOIC) 14.dp else 22.dp

@Composable internal fun SectionCard(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val theme = LocalAppTheme.current
    val shape = RoundedCornerShape(cardRadius(theme))
    Card(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier), shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = if (theme == AppTheme.STOIC) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable internal fun GenerationBadge(kind: GenerationKind) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(generationKindLabel(kind), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable internal fun AnswerMetadata(answer: SavedEncouragement) {
    Text(answer.personaName?.let { stringResource(R.string.generated_persona, it) }
        ?: stringResource(R.string.persona_not_recorded), style = MaterialTheme.typography.titleMedium)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GenerationBadge(answer.kind)
        Text(answerDisplayTime(answer.generatedAt, java.time.ZoneId.systemDefault(),LocalAppLocale.current), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
