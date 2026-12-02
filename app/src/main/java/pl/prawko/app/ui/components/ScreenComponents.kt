package pl.prawko.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

@Composable
internal fun ScreenTitle(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        description?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
internal fun ContentCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun IconTile(
    symbol: PrawkoSymbol,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.size(38.dp),
        shape = MaterialTheme.shapes.small,
        color = if (accent) colors.secondaryContainer else colors.tertiaryContainer,
        contentColor = if (accent) colors.onSecondaryContainer else colors.onTertiaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) { PrawkoIcon(symbol, Modifier.size(19.dp)) }
    }
}

@Composable
internal fun LabelPill(
    text: String,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    tint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(shape = CircleShape, color = container, contentColor = tint) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun ActionTile(
    title: String,
    icon: PrawkoSymbol,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    selected: Boolean? = null,
    accent: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val isSelected = selected == true
    val border by animateColorAsState(if (isSelected) colors.primary else colors.outlineVariant, tween(180), label = "Obramowanie")
    val color by animateColorAsState(if (isSelected) colors.secondaryContainer else colors.surface, tween(180), label = "Tło karty")
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconTile(icon, accent = accent)
                PrawkoIcon(
                    if (isSelected) PrawkoSymbol.CHECK else PrawkoSymbol.CHEVRON_RIGHT,
                    Modifier.size(17.dp),
                    tint = if (isSelected) colors.primary else colors.onSurfaceVariant,
                )
            }
            Text(title, style = MaterialTheme.typography.titleSmall)
            detail?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (selected == null) {
        Surface(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.large, color = color, border = BorderStroke(1.dp, border), content = content)
    } else {
        Surface(shape = MaterialTheme.shapes.large, color = color, border = BorderStroke(1.dp, border), modifier = modifier) {
            Box(Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)) { content() }
        }
    }
}

@Composable
internal fun ProgressTrack(
    fraction: Float,
    description: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    track: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    animated: Boolean = true,
) {
    val progress by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(if (animated) 220 else 0), label = "Postęp")
    LinearProgressIndicator(
        progress = { progress },
        modifier = modifier.fillMaxWidth().height(5.dp).semantics { stateDescription = description },
        color = color,
        trackColor = track,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

@Composable
internal fun ProgressRing(
    fraction: Float,
    color: Color,
    track: Color,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
) {
    val progress by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(260), label = "Wskaźnik wyniku")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.matchParentSize().semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f) },
        ) {
            val stroke = 6.dp.toPx()
            val diameter = (size.minDimension - stroke).coerceAtLeast(0f)
            val top = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val bounds = Size(diameter, diameter)
            val style = Stroke(stroke, cap = StrokeCap.Round)
            drawArc(track, -90f, 360f, false, top, bounds, style = style)
            if (progress > 0) drawArc(color, -90f, 360f * progress, false, top, bounds, style = style)
        }
        label?.invoke()
    }
}

@Composable
internal fun QuestionWorkspace(
    modifier: Modifier = Modifier,
    context: @Composable ColumnScope.() -> Unit,
    answers: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val wide = maxWidth >= 730.dp && LocalDensity.current.fontScale <= 1.3f
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(12.dp), content = context)
                    Column(Modifier.weight(1f).widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = answers)
                }
            } else {
                context()
                answers()
            }
        }
    }
}
