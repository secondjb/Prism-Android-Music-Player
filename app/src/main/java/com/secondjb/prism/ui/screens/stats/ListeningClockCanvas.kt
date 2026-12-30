package com.secondjb.prism.ui.screens.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.secondjb.prism.core.stats.DailyStatPoint
import com.secondjb.prism.ui.theme.PillShape
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private fun formatHourLabel(hour: Int): String {
    val h = ((hour % 24) + 24) % 24
    return when (h) {
        0 -> "12 AM"
        in 1..11 -> "$h AM"
        12 -> "12 PM"
        else -> "${h - 12} PM"
    }
}

private fun formatShortHour(hour: Int): String = hour.toString()

/**
 * `stats.fm`-inspired 24-hour radial listening clock rendered with Jetpack Compose [Canvas].
 * 0h is placed at 12 o'clock, 6h at 3 o'clock, 12h at 6 o'clock, 18h at 9 o'clock.
 */
@Composable
fun ListeningClockCanvas(
    title: String,
    values: List<Float>,
    accentColor: Color,
    unitLabel: String,
    modifier: Modifier = Modifier
) {
    val normalized = remember(values) {
        List(24) { idx -> values.getOrElse(idx) { 0f }.coerceAtLeast(0f) }
    }
    val maxVal = remember(normalized) { normalized.maxOrNull()?.coerceAtLeast(0f) ?: 0f }
    val peakHour = remember(normalized) {
        if (maxVal <= 0f) null else normalized.indices.maxByOrNull { normalized[it] }
    }
    var selectedHour by remember { mutableStateOf<Int?>(null) }
    val textMeasurer = rememberTextMeasurer()

    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val trackRingColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val innerFaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = surfaceColor
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val dx = offset.x - cx
                            val dy = offset.y - cy
                            val dist = hypot(dx, dy)
                            val outerR = min(cx, cy) * 0.96f
                            if (dist <= outerR) {
                                // Map angle so 12 o'clock (-90°) is hour 0, clockwise
                                var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 90.0
                                if (deg < 0.0) deg += 360.0
                                val hour = ((deg / 15.0).toInt()).coerceIn(0, 23)
                                selectedHour = if (selectedHour == hour) null else hour
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val outerRadius = min(cx, cy) * 0.96f
                    val innerRadius = outerRadius * 0.46f
                    val maxBarLength = outerRadius - innerRadius
                    val sweep = 15f
                    val gap = 1.2f

                    // Outer dark ring background
                    drawCircle(
                        color = trackRingColor,
                        radius = outerRadius,
                        center = Offset(cx, cy)
                    )

                    // 24 radial wedge bars
                    for (hour in 0 until 24) {
                        val value = normalized[hour]
                        val fraction = if (maxVal > 0f) (value / maxVal).coerceIn(0f, 1f) else 0f
                        val isSelected = selectedHour == hour
                        val hasSelection = selectedHour != null

                        val barOuterR = if (value > 0f) {
                            innerRadius + (maxBarLength * (0.14f + 0.86f * fraction))
                        } else {
                            innerRadius + (maxBarLength * 0.06f)
                        }

                        val startAngle = -90f + hour * sweep + gap / 2f
                        val barAlpha = when {
                            value <= 0f -> 0.08f
                            isSelected -> 1f
                            hasSelection -> 0.35f
                            else -> 0.55f + 0.45f * fraction
                        }

                        val barRadius = barOuterR - innerRadius
                        val strokeWidth = barRadius.coerceAtLeast(1f)
                        val midRadius = innerRadius + strokeWidth / 2f

                        drawArc(
                            color = accentColor.copy(alpha = barAlpha),
                            startAngle = startAngle,
                            sweepAngle = sweep - gap,
                            useCenter = false,
                            topLeft = Offset(cx - midRadius, cy - midRadius),
                            size = Size(midRadius * 2f, midRadius * 2f),
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                        )
                    }

                    // Subtle dark radial separator lines between hours
                    for (hour in 0 until 24) {
                        val rad = (-90f + hour * sweep) * (PI / 180.0)
                        val startX = cx + innerRadius * cos(rad).toFloat()
                        val startY = cy + innerRadius * sin(rad).toFloat()
                        val endX = cx + outerRadius * cos(rad).toFloat()
                        val endY = cy + outerRadius * sin(rad).toFloat()
                        drawLine(
                            color = surfaceColor.copy(alpha = 0.7f),
                            start = Offset(startX, startY),
                            end = Offset(endX, endY),
                            strokeWidth = 1.2f
                        )
                    }

                    // Inner clock face circle
                    drawCircle(
                        color = innerFaceColor,
                        radius = innerRadius,
                        center = Offset(cx, cy)
                    )

                    // 24 tiny tick marks inside clock face
                    for (hour in 0 until 24) {
                        val rad = (-90f + hour * sweep) * (PI / 180.0)
                        val isCardinal = hour % 6 == 0
                        val tOuter = innerRadius * 0.92f
                        val tInner = innerRadius * if (isCardinal) 0.78f else 0.85f
                        drawLine(
                            color = if (isCardinal) accentColor.copy(alpha = 0.85f) else tickColor,
                            start = Offset(cx + tInner * cos(rad).toFloat(), cy + tInner * sin(rad).toFloat()),
                            end = Offset(cx + tOuter * cos(rad).toFloat(), cy + tOuter * sin(rad).toFloat()),
                            strokeWidth = if (isCardinal) 2f else 1f
                        )
                    }

                    // Cardinal labels: 0, 6, 12, 18
                    val labelRadius = innerRadius * 0.56f
                    val labelStyle = TextStyle(
                        color = labelColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    listOf(0, 6, 12, 18).forEach { h ->
                        val rad = (-90f + h * sweep) * (PI / 180.0)
                        val measured = textMeasurer.measure(formatShortHour(h), style = labelStyle)
                        val lx = cx + labelRadius * cos(rad).toFloat() - measured.size.width / 2f
                        val ly = cy + labelRadius * sin(rad).toFloat() - measured.size.height / 2f
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(lx, ly)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val activeHour = selectedHour ?: peakHour
            val pillText = if (activeHour != null && maxVal > 0f) {
                val displayVal = normalized[activeHour].roundToInt()
                "${formatHourLabel(activeHour)} · $displayVal $unitLabel"
            } else {
                "No data yet"
            }

            Surface(
                shape = PillShape,
                color = if (selectedHour != null) accentColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHighest
            ) {
                Text(
                    text = pillText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selectedHour != null) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    color = if (selectedHour != null) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/**
 * Rounded M3 Expressive vertical bar chart displaying [DailyStatPoint] activity over the selected period.
 * Supports tap-to-inspect for any day bar.
 */
@Composable
fun DailyActivityBarChart(
    dailySeries: List<DailyStatPoint>,
    showMinutes: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val values = remember(dailySeries, showMinutes) {
        dailySeries.map { if (showMinutes) it.minutes.toFloat() else it.streams.toFloat() }
    }
    val maxVal = remember(values) { values.maxOrNull()?.coerceAtLeast(1f) ?: 1f }
    val peakIndex = remember(values) {
        if (values.isEmpty()) null else values.indices.maxByOrNull { values[it] }
    }
    var selectedIndex by remember(dailySeries) { mutableStateOf<Int?>(null) }

    val unitLabel = if (showMinutes) "min" else "streams"

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Daily Activity",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                val activeIdx = selectedIndex ?: peakIndex
                val badgeText = if (activeIdx != null && activeIdx in dailySeries.indices) {
                    val pt = dailySeries[activeIdx]
                    val v = if (showMinutes) pt.minutes.toInt() else pt.streams
                    "${pt.dateLabel.takeLast(5)} · $v $unitLabel"
                } else {
                    "No activity"
                }
                Surface(
                    shape = PillShape,
                    color = accentColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (dailySeries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No listening activity logged in this period",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .pointerInput(dailySeries.size) {
                            detectTapGestures { offset ->
                                val count = dailySeries.size.coerceAtLeast(1)
                                val idx = ((offset.x / size.width) * count).toInt().coerceIn(0, count - 1)
                                selectedIndex = if (selectedIndex == idx) null else idx
                            }
                        }
                ) {
                    val count = values.size
                    val slotWidth = size.width / count.toFloat()
                    val barWidth = (slotWidth * 0.62f).coerceIn(4f, 36f)
                    val bottomPad = 6f
                    val maxBarHeight = (size.height - bottomPad - 8f).coerceAtLeast(8f)

                    for (i in 0 until count) {
                        val frac = (values[i] / maxVal).coerceIn(0f, 1f)
                        val barH = (maxBarHeight * frac).coerceAtLeast(if (values[i] > 0f) 6f else 2f)
                        val x = i * slotWidth + (slotWidth - barWidth) / 2f
                        val y = size.height - bottomPad - barH
                        val isSelected = selectedIndex == i
                        val hasSelection = selectedIndex != null
                        val alpha = when {
                            isSelected -> 1f
                            hasSelection -> 0.35f
                            i == peakIndex -> 1f
                            else -> 0.5f + 0.35f * frac
                        }
                        drawRoundRect(
                            color = accentColor.copy(alpha = alpha),
                            topLeft = Offset(x, y),
                            size = Size(barWidth, barH),
                            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = dailySeries.first().dateLabel.takeLast(5),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (dailySeries.size > 2) {
                        Text(
                            text = "Peak: ${maxVal.roundToInt()} $unitLabel",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = dailySeries.last().dateLabel.takeLast(5),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
