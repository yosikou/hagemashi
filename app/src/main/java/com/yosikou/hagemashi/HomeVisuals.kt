package com.yosikou.hagemashi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

internal fun weightText(kg: Double, unit: WeightUnit, locale: Locale, decimals: Int = 1): String =
    localizedNumber(unit.display(BigDecimal.valueOf(kg).toPlainString(), decimals), locale, decimals)

internal fun signedWeightText(changeKg: Double, unit: WeightUnit, locale: Locale): String {
    val rounded = BigDecimal(unit.display(BigDecimal.valueOf(kotlin.math.abs(changeKg)).toPlainString(), 1))
    val sign = if (rounded.signum() == 0) "±" else if (changeKg < 0) "−" else "+"
    return sign + localizedNumber(rounded.toPlainString(), locale, 1)
}

internal fun situationBadge(value: Situation): Int? = when (value) {
    Situation.GOAL_REACHED -> R.string.badge_goal_reached
    Situation.HALFWAY -> R.string.badge_halfway
    Situation.STEP -> R.string.badge_step
    Situation.KEEP_STREAK -> R.string.badge_keep
    Situation.WELCOME_BACK -> R.string.badge_welcome
    Situation.PLATEAU -> R.string.badge_plateau
    Situation.MISSED -> R.string.badge_missed
    Situation.NONE -> null
}

@Composable internal fun PersonaAvatar(background: Color, face: Color, size: androidx.compose.ui.unit.Dp = 40.dp) {
    Canvas(Modifier.size(size)) {
        drawCircle(background)
        val r = this.size.minDimension / 2
        drawCircle(face, r * 0.09f, Offset(center.x - r * 0.25f, center.y - r * 0.1f))
        drawCircle(face, r * 0.09f, Offset(center.x + r * 0.25f, center.y - r * 0.1f))
        val smile = Path().apply { moveTo(center.x - r * 0.3f, center.y + r * 0.2f); quadraticTo(center.x, center.y + r * 0.5f, center.x + r * 0.3f, center.y + r * 0.2f) }
        drawPath(smile, face, style = Stroke(width = r * 0.09f, cap = StrokeCap.Round))
    }
}

// Static (no animation), drawn only behind a celebration on its own day.
@Composable private fun Confetti(modifier: Modifier, colors: List<Color>) {
    Canvas(modifier) {
        val spots = listOf(0.72f to 0.08f, 0.83f to 0.2f, 0.92f to 0.07f, 0.78f to 0.32f, 0.9f to 0.36f, 0.64f to 0.24f, 0.96f to 0.22f)
        spots.forEachIndexed { i, (x, y) ->
            val at = Offset(size.width * x, size.height * y)
            rotate(listOf(25f, -30f, 60f, 10f, -45f, 40f, -15f)[i], at) {
                drawRoundRect(colors[i % colors.size], at, Size(10.dp.toPx(), 5.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
        }
    }
}

@Composable internal fun EncouragementHero(answer: SavedEncouragement?, today: LocalDate, zone: ZoneId, detail: (String) -> Unit) {
    val theme = LocalAppTheme.current
    val colors = MaterialTheme.colorScheme
    val current = answer != null && answer.generatedAt.atZone(zone).toLocalDate() == today
    val situation = if (current) answer!!.situation else Situation.NONE
    val filled = theme == AppTheme.BRIGHT && situation.celebration
    val container = if (filled) colors.primary else colors.surfaceContainerLowest
    val content = if (filled) colors.onPrimary else colors.onSurface
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(cardRadius(theme) + 4.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        border = if (theme == AppTheme.STOIC) androidx.compose.foundation.BorderStroke(1.dp, colors.outline) else null) {
        Box {
            if (filled) Confetti(Modifier.matchParentSize(), listOf(Color(0xFFFFD36B), Color.White, Color(0xFFFFB38A)))
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PersonaAvatar(if (filled) colors.onPrimary else colors.primaryContainer, if (filled) colors.primary else colors.primary)
                    Column(Modifier.weight(1f)) {
                        Text(answer?.personaName ?: stringResource(R.string.home_latest), style = MaterialTheme.typography.titleMedium)
                        if (answer != null) Text(answerDisplayTime(answer.generatedAt, zone, LocalAppLocale.current), style = MaterialTheme.typography.bodyMedium,
                            color = if (filled) content else colors.onSurfaceVariant)
                    }
                }
                situationBadge(situation)?.let { badge ->
                    Surface(shape = RoundedCornerShape(12.dp), color = if (filled) colors.onPrimary else if (theme == AppTheme.STOIC) colors.secondary else colors.primaryContainer,
                        contentColor = if (filled) colors.primary else if (theme == AppTheme.STOIC) colors.onSecondary else colors.onPrimaryContainer) {
                        Text(stringResource(badge), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (answer == null) Text(stringResource(R.string.no_encouragement), style = MaterialTheme.typography.bodyLarge)
                else {
                    Text(notificationShort(answer.short, stringResource(R.string.notification_fallback)), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { detail(answer.id) }, colors = ButtonDefaults.textButtonColors(contentColor = if (filled) content else colors.primary),
                        contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.read_full)) }
                }
            }
        }
    }
}

@Composable internal fun WeightTiles(latest: HealthSample?, summary: WeightSummary, cfg: AppSettings, zone: ZoneId) {
    val locale = LocalAppLocale.current
    val unit = cfg.weightUnit
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { SectionCard {
            Text(stringResource(R.string.home_weight), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (latest == null) Text(stringResource(R.string.home_weight_missing), style = MaterialTheme.typography.bodyMedium)
            else {
                Text(stringResource(R.string.weight_value_unit, weightText(latest.value, unit, locale), unit.symbol), style = MaterialTheme.typography.headlineMedium)
                Text(measurementDisplayTime(latest.measuredAt.toString(), zone, locale).orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } }
        val average = summary.average
        if (average != null) Box(Modifier.weight(1f)) { SectionCard {
            val sinceStart = !summary.keep && summary.baseline != null
            Text(stringResource(if (sinceStart) R.string.home_since_start else R.string.home_average), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.weight_value_unit, if (sinceStart) signedWeightText(average - summary.baseline!!, unit, locale) else weightText(average, unit, locale), unit.symbol),
                style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Text(stringResource(if (sinceStart) R.string.home_since_start_note else R.string.home_average_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
}

@Composable internal fun GoalProgressCard(summary: WeightSummary, cfg: AppSettings) {
    val locale = LocalAppLocale.current
    val unit = cfg.weightUnit
    val goal = summary.goal ?: return
    val theme = LocalAppTheme.current
    SectionCard {
        if (summary.keep) {
            Text(stringResource(R.string.home_keep_title, weightText(goal, unit, locale), unit.symbol), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.home_keep_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        Text(stringResource(R.string.home_progress_title, weightText(goal, unit, locale), unit.symbol), style = MaterialTheme.typography.titleMedium)
        val ratio = summary.ratio
        val average = summary.average
        if (ratio != null && average != null) {
            val remaining = kotlin.math.abs(goal - average).takeIf { (summary.direction == GoalDirection.LOSE && average > goal) || (summary.direction == GoalDirection.GAIN && average < goal) } ?: 0.0
            Text(stringResource(R.string.home_progress_remaining, weightText(remaining, unit, locale), unit.symbol, (ratio * 100).toInt()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val track = MaterialTheme.colorScheme.surfaceVariant
            val fill = if (theme == AppTheme.BRIGHT) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
            Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(track)
                .semantics { contentDescription = "${(ratio * 100).toInt()}%" }) {
                Box(Modifier.fillMaxWidth(ratio.toFloat()).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(fill))
            }
            summary.eta?.let { Text(stringResource(R.string.home_eta, localizedDay(it, locale)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else Text(stringResource(R.string.home_progress_waiting), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        cfg.goalDate?.let { Text(stringResource(R.string.home_goal_date, localizedDay(it, locale)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable internal fun WeightGraphCard(summary: WeightSummary, today: LocalDate, health: () -> Unit) {
    val start = today.minusDays(13)
    val days = summary.days.filter { !it.day.isBefore(start) && !it.day.isAfter(today) }
    val averages = days.mapNotNull { d -> sevenDayAverage(summary.days, d.day)?.let { DailyWeight(d.day, it) } }
    val colors = MaterialTheme.colorScheme
    val graphLabel = stringResource(R.string.home_graph_description)
    SectionCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.home_graph_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.home_graph_legend), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        if (days.size < 2) Text(stringResource(R.string.home_graph_missing), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        else {
            val values = days.map { it.kg } + averages.map { it.kg }
            val low = values.min() - 0.2
            val high = values.max() + 0.2
            val faint = colors.primary.copy(alpha = 0.35f)
            val bold = colors.primary
            val dot = if (LocalAppTheme.current == AppTheme.STOIC) colors.secondary else colors.primary
            Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = graphLabel }) {
                fun point(d: DailyWeight) = Offset(size.width * (java.time.temporal.ChronoUnit.DAYS.between(start, d.day) / 13f),
                    (size.height * (1 - (d.kg - low) / (high - low))).toFloat())
                fun line(list: List<DailyWeight>, color: Color, width: Float) {
                    if (list.size < 2) return
                    val path = Path().apply { list.forEachIndexed { i, d -> val p = point(d); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                    drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round))
                }
                line(days, faint, 2.dp.toPx())
                line(averages, bold, 3.dp.toPx())
                drawCircle(dot, 4.dp.toPx(), point(days.last()))
            }
        }
        TextButton(onClick = health, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.health_settings)) }
    }
}

@Composable internal fun ThemeSettings(app: AppViewModel, cfg: AppSettings, back: () -> Unit) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    Page(R.string.theme_title, back) {
        Text(stringResource(R.string.theme_help))
        AppTheme.entries.forEach { theme ->
            val preview = themeColors(theme, themeIsDark(theme, systemDark))
            val selected = cfg.theme == theme
            SectionCard {
                Row(Modifier.fillMaxWidth().selectable(selected = selected, enabled = !app.saving, role = Role.RadioButton) { app.change { it.copy(theme = theme) } },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RadioButton(selected = selected, onClick = null)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(themeName(theme)), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(themeDescription(theme)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // A tiny home screen: background, a card and the accent.
                    Box(Modifier.size(width = 64.dp, height = 56.dp).clip(RoundedCornerShape(10.dp)).background(preview.background).padding(6.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(5.dp)).background(preview.surfaceContainerLowest))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(14.dp).clip(CircleShape).background(preview.primary))
                                Box(Modifier.size(14.dp).clip(CircleShape).background(preview.tertiary))
                            }
                        }
                    }
                }
            }
        }
        SettingsStatus(app)
    }
}
internal fun themeName(theme: AppTheme) = when (theme) { AppTheme.SOFT -> R.string.theme_soft; AppTheme.BRIGHT -> R.string.theme_bright; AppTheme.STOIC -> R.string.theme_stoic }
internal fun themeDescription(theme: AppTheme) = when (theme) { AppTheme.SOFT -> R.string.theme_soft_desc; AppTheme.BRIGHT -> R.string.theme_bright_desc; AppTheme.STOIC -> R.string.theme_stoic_desc }
