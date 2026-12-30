package com.secondjb.prism.ui.screens.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private fun formatHourRange(hour: Int): String {
    val h1 = ((hour % 24) + 24) % 24
    val h2 = (h1 + 1) % 24
    return "${h1.toString().padStart(2, '0')}:00–${h2.toString().padStart(2, '0')}:00"
}

private fun formatClockValue(value: Float, isMinutes: Boolean): String {
    return if (isMinutes) {
        val totalMin = value.roundToInt()
        if (totalMin >= 60) {
            val h = totalMin / 60
            val m = totalMin % 60
            if (m > 0) "${h}h ${m}m" else "${h}h"
        } else {
            "${totalMin}m"
        }
    } else {
        value.roundToInt().toString()
    }
}

private fun formatShortHour(hour: Int): String = hour.toString()

private fun hourFromOffset(
    offset: Offset,
    cx: Float,
    cy: Float,
    innerRadius: Float,
    maxRadius: Float
): Int? {
    val dx = offset.x - cx
    val dy = offset.y - cy
    val dist = hypot(dx, dy)
    if (dist < innerRadius || dist > maxRadius + 16f) return null
    var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 90.0
    if (deg < 0.0) deg += 360.0
    return (deg / 15.0).toInt().coerceIn(0, 23)
}

private fun buildWedgePath(
    cx: Float,
    cy: Float,
    innerR: Float,
    outerR: Float,
    startAngleDeg: Float,
    sweepAngleDeg: Float
): Path {
    val outerRect = Rect(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
    val innerRect = Rect(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
    return Path().apply {
        arcTo(outerRect, startAngleDeg, sweepAngleDeg, forceMoveTo = true)
        arcTo(innerRect, startAngleDeg + sweepAngleDeg, -sweepAngleDeg, forceMoveTo = false)
        close()
    }
}

/**
 * Refined 24-hour radial listening clock rendered with Jetpack Compose [Canvas].
 * Inspired by Prism Windows' `ListeningClockSvg`, adapted for mobile touch (tap + drag-scrub).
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
    val isMinutes = remember(unitLabel) { unitLabel.trim().lowercase().startsWith("min") }
    val normalized = remember(values) {
        List(24) { idx -> values.getOrElse(idx) { 0f }.coerceAtLeast(0f) }
    }
    val maxVal = remember(normalized) { normalized.maxOrNull()?.coerceAtLeast(0f) ?: 0f }
    val totalVal = remember(normalized) { normalized.sum() }
    val peakHour = remember(normalized) {
        if (maxVal <= 0f) null else normalized.indices.maxByOrNull { normalized[it] }
    }
    var selectedHour by remember { mutableStateOf<Int?>(null) }
    val textMeasurer = rememberTextMeasurer()

    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val ringColor = onSurfaceColor.copy(alpha = 0.08f)
    val innerFaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val innerBorderColor = onSurfaceColor.copy(alpha = 0.10f)
    val tickColor = onSurfaceColor.copy(alpha = 0.16f)
    val cardinalTickColor = onSurfaceColor.copy(alpha = 0.42f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val subtleLabelColor = onSurfaceColor.copy(alpha = 0.50f)
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f) }

    val rangePillText = when {
        selectedHour != null -> formatHourRange(selectedHour!!)
        peakHour != null && maxVal > 0f -> "Peak ${peakHour.toString().padStart(2, '0')}:00"
        else -> "—"
    }
    val footerText = if (selectedHour != null) {
        val v = normalized[selectedHour!!]
        val formattedVal = formatClockValue(v, isMinutes)
        if (isMinutes) "${formatHourRange(selectedHour!!)} · $formattedVal"
        else "${formatHourRange(selectedHour!!)} · $formattedVal $unitLabel"
    } else {
        "Tap or drag clock"
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = surfaceColor
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Compact Mobile Card Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = onSurfaceColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Surface(
                    shape = PillShape,
                    color = if (selectedHour != null) accentColor.copy(alpha = 0.18f)
                    else MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Text(
                        text = rangePillText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selectedHour != null) FontWeight.Bold else FontWeight.Medium,
                        color = if (selectedHour != null) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .pointerInput(Unit) {
                        val marginPx = 22.dp.toPx()
                        detectTapGestures { offset ->
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val maxRadius = (min(cx, cy) - marginPx).coerceAtLeast(1f)
                            val innerRadius = maxRadius * 0.40f
                            val dist = hypot(offset.x - cx, offset.y - cy)
                            if (dist < innerRadius) {
                                // Tapping center clears selection
                                selectedHour = null
                            } else {
                                val hour = hourFromOffset(offset, cx, cy, innerRadius, maxRadius)
                                if (hour != null) {
                                    selectedHour = if (selectedHour == hour) null else hour
                                }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        val marginPx = 22.dp.toPx()
                        detectDragGestures(
                            onDragStart = { offset ->
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val maxRadius = (min(cx, cy) - marginPx).coerceAtLeast(1f)
                                val innerRadius = maxRadius * 0.40f
                                val hour = hourFromOffset(offset, cx, cy, innerRadius * 0.5f, maxRadius)
                                if (hour != null) selectedHour = hour
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val maxRadius = (min(cx, cy) - marginPx).coerceAtLeast(1f)
                                val innerRadius = maxRadius * 0.40f
                                val hour = hourFromOffset(change.position, cx, cy, innerRadius * 0.5f, maxRadius)
                                if (hour != null) selectedHour = hour
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val marginPx = 22.dp.toPx()
                    val maxRadius = (min(cx, cy) - marginPx).coerceAtLeast(1f)
                    val innerRadius = maxRadius * 0.40f
                    val maxBarLength = maxRadius - innerRadius
                    val minWedgePx = 4.dp.toPx()
                    val sweep = 15f
                    val gap = 1.6f

                    // 1. Concentric guide rings (33% dashed, 66% dashed, 100% solid)
                    listOf(0.33f, 0.66f, 1.0f).forEachIndexed { idx, frac ->
                        val r = innerRadius + maxBarLength * frac
                        drawCircle(
                            color = ringColor,
                            radius = r,
                            center = Offset(cx, cy),
                            style = Stroke(
                                width = 1.dp.toPx(),
                                pathEffect = if (idx < 2) dashEffect else null
                            )
                        )
                    }

                    // 2. 24 radial hour wedges with highlight stroke on selection
                    val hasSelection = selectedHour != null
                    for (hour in 0 until 24) {
                        val value = normalized[hour]
                        val ratio = if (maxVal > 0f) (value / maxVal).coerceIn(0f, 1f) else 0f
                        val isSelected = selectedHour == hour

                        val wedgeOuterR = if (value > 0f) {
                            innerRadius + max(minWedgePx, ratio * maxBarLength)
                        } else {
                            innerRadius + 2.5.dp.toPx()
                        }

                        val startAngle = -90f + hour * sweep + gap / 2f
                        val wedgeSweep = sweep - gap

                        val baseColor = if (value > 0f) {
                            lerp(
                                onSurfaceColor.copy(alpha = 0.08f),
                                accentColor,
                                0.28f + 0.72f * ratio
                            )
                        } else {
                            onSurfaceColor.copy(alpha = 0.045f)
                        }
                        val fillColor = if (hasSelection && !isSelected) {
                            baseColor.copy(alpha = baseColor.alpha * 0.35f)
                        } else {
                            baseColor
                        }

                        val wedgePath = buildWedgePath(
                            cx = cx,
                            cy = cy,
                            innerR = innerRadius,
                            outerR = wedgeOuterR,
                            startAngleDeg = startAngle,
                            sweepAngleDeg = wedgeSweep
                        )

                        drawPath(path = wedgePath, color = fillColor, style = Fill)

                        if (isSelected) {
                            drawPath(
                                path = wedgePath,
                                color = Color.White,
                                style = Stroke(width = 1.5.dp.toPx())
                            )
                        }
                    }

                    // 3. Inner dial circle with crisp border
                    drawCircle(
                        color = innerFaceColor,
                        radius = innerRadius,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = innerBorderColor,
                        radius = innerRadius,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx())
                    )

                    // 4. Outer 3-hour tick marks
                    val tickInner = maxRadius + 2.dp.toPx()
                    for (h in listOf(0, 3, 6, 9, 12, 15, 18, 21)) {
                        val isCardinal = h % 6 == 0
                        val tickOuter = maxRadius + if (isCardinal) 6.5.dp.toPx() else 4.dp.toPx()
                        val rad = (-90f + h * sweep) * (PI / 180.0)
                        drawLine(
                            color = if (isCardinal) cardinalTickColor else tickColor,
                            start = Offset(
                                cx + tickInner * cos(rad).toFloat(),
                                cy + tickInner * sin(rad).toFloat()
                            ),
                            end = Offset(
                                cx + tickOuter * cos(rad).toFloat(),
                                cy + tickOuter * sin(rad).toFloat()
                            ),
                            strokeWidth = if (isCardinal) 1.5.dp.toPx() else 1.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // 5. Cardinal labels outside outer ring: 0, 6, 12, 18
                    val labelRadius = maxRadius + 14.dp.toPx()
                    val labelStyle = TextStyle(
                        color = labelColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    )
                    listOf(0, 6, 12, 18).forEach { h ->
                        val rad = (-90f + h * sweep) * (PI / 180.0)
                        val measured = textMeasurer.measure(formatShortHour(h), style = labelStyle)
                        val lx = cx + labelRadius * cos(rad).toFloat() - measured.size.width / 2f
                        val ly = cy + labelRadius * sin(rad).toFloat() - measured.size.height / 2f
                        drawText(textLayoutResult = measured, topLeft = Offset(lx, ly))
                    }

                    // 6. Live center readout inside inner dial
                    val displayValue = if (selectedHour != null) normalized[selectedHour!!] else totalVal
                    val valueText = formatClockValue(displayValue, isMinutes)
                    val subText = if (selectedHour != null) {
                        "${selectedHour.toString().padStart(2, '0')}h"
                    } else if (isMinutes) {
                        "total time"
                    } else {
                        "total plays"
                    }

                    val valueStyle = TextStyle(
                        color = onSurfaceColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    )
                    val subStyle = TextStyle(
                        color = subtleLabelColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium
                    )

                    val measuredVal = textMeasurer.measure(valueText, style = valueStyle)
                    val measuredSub = textMeasurer.measure(subText, style = subStyle)
                    val totalTextHeight = measuredVal.size.height + measuredSub.size.height - 2.dp.toPx()
                    val startY = cy - totalTextHeight / 2f

                    drawText(
                        textLayoutResult = measuredVal,
                        topLeft = Offset(cx - measuredVal.size.width / 2f, startY)
                    )
                    drawText(
                        textLayoutResult = measuredSub,
                        topLeft = Offset(
                            cx - measuredSub.size.width / 2f,
                            startY + measuredVal.size.height - 2.dp.toPx()
                        )
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Subtle Footer Caption
            Text(
                text = footerText,
                style = MaterialTheme.typography.labelSmall,
                color = if (selectedHour != null) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (selectedHour != null) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
