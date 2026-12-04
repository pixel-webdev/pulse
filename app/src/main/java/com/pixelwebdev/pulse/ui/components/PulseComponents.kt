package com.pixelwebdev.pulse.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelwebdev.pulse.R
import com.pixelwebdev.pulse.data.monitor.ChartPoint
import com.pixelwebdev.pulse.domain.BeatScheduler
import com.pixelwebdev.pulse.domain.EcgPath
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.domain.ZoneTimes
import com.pixelwebdev.pulse.domain.formatElapsed
import com.pixelwebdev.pulse.ui.theme.OrbitronFont
import com.pixelwebdev.pulse.ui.theme.PulseArt
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont

@Composable
fun LiveHeart(
    scale: Float,
    glowAlpha: Float,
    bodyAlpha: Float,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val layer = Modifier
        .size(210.dp)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin.Center
        }
    Box(modifier.size(220.dp), contentAlignment = Alignment.Center) {
        if (glowAlpha > 0.01f) {
            Image(
                painter = painterResource(PulseArt.heartGlow),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(tint, BlendMode.SrcIn),
                modifier = layer.graphicsLayer { alpha = glowAlpha },
            )
        }
        Image(
            painter = painterResource(PulseArt.heartBody),
            contentDescription = stringResource(R.string.heart_content_description),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(tint, BlendMode.Modulate),
            modifier = layer.graphicsLayer { alpha = bodyAlpha },
        )
    }
}

@Composable
fun ZoneChip(zone: HeartRateZone, percent: Int?, color: Color, modifier: Modifier = Modifier) {
    val band = if (zone == HeartRateZone.REST && percent != null && percent < 50) {
        "UNDER 50%"
    } else {
        ZoneMath.zonePercentLabel(zone)
    }
    Text(
        text = "${zone.label.uppercase()}  ·  $band",
        color = color,
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        letterSpacing = 1.4.sp,
        modifier = modifier
            .clip(RoundedCornerShape(99.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.85f), RoundedCornerShape(99.dp))
            .padding(horizontal = 14.dp, vertical = 4.dp),
    )
}

@Composable
fun EcgStrip(
    beats: List<BeatScheduler.BeatMark>,
    nowSec: Double,
    color: Color,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val points = remember {
        context.resources.openRawResource(PulseArt.ecgLine).bufferedReader().use { reader ->
            EcgPath.pointsFromSvg(reader.readText())
        }
    }
    Canvas(modifier.height(64.dp).fillMaxWidth()) {
        val baseline = size.height * 0.72f
        val amplitude = size.height * 0.62f
        drawLine(
            color = PulsePalette.grid,
            start = Offset(0f, baseline),
            end = Offset(size.width, baseline),
            strokeWidth = 1.dp.toPx(),
        )
        val samples = 280
        var previous: Offset? = null
        if (!animate) {
            for (index in 0 until samples) {
                val u = index / (samples - 1f)
                val svgY = EcgPath.yAt(points, u * 1000f)
                val point = Offset(u * size.width, baseline - (280f - svgY) / 240f * amplitude)
                previous?.let { start ->
                    drawLine(color.copy(alpha = 0.55f), start, point, 1.8.dp.toPx(), StrokeCap.Round)
                }
                previous = point
            }
            return@Canvas
        }
        val windowSec = 3.0
        for (index in 0 until samples) {
            val xFrac = index / (samples - 1f)
            val t = nowSec - windowSec + xFrac * windowSec
            val beat = beats.lastOrNull { t >= it.startSec && t < it.startSec + it.periodSec + 0.02 }
            val point = if (beat == null) {
                Offset(xFrac * size.width, baseline)
            } else {
                val u = ((t - beat.startSec) / beat.periodSec).toFloat().coerceIn(0f, 1f)
                val svgY = EcgPath.yAt(points, u * 1000f)
                Offset(xFrac * size.width, baseline - (280f - svgY) / 240f * amplitude)
            }
            val age = (nowSec - t).toFloat()
            val alpha = when {
                age < 0.08f -> 1f
                age < 1.2f -> 0.28f + (1.2f - age) / 1.2f * 0.62f
                else -> 0.10f
            }
            previous?.let { start ->
                drawLine(
                    color.copy(alpha = alpha.coerceIn(0f, 1f)),
                    start,
                    point,
                    if (age < 0.08f) 2.4.dp.toPx() else 1.6.dp.toPx(),
                    StrokeCap.Round,
                )
            }
            previous = point
        }
        val head = previous
        if (head != null) {
            drawCircle(PulsePalette.highlight, 3.dp.toPx(), head)
            drawCircle(color.copy(alpha = 0.35f), 7.dp.toPx(), head)
        }
    }
}

@Composable
fun ZoneBar(zones: ZoneTimes, modifier: Modifier = Modifier) {
    val total = zones.totalMs().toFloat()
    val shape = RoundedCornerShape(99.dp)
    if (total <= 0f) {
        Box(
            modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(shape)
                .background(PulsePalette.stroke),
        )
        return
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(shape),
    ) {
        ZoneSegment(zones.restMs, total, PulsePalette.zoneRest)
        ZoneSegment(zones.fatBurnMs, total, PulsePalette.zoneFatBurn)
        ZoneSegment(zones.cardioMs, total, PulsePalette.zoneCardio)
        ZoneSegment(zones.peakMs, total, PulsePalette.zonePeak)
    }
}

@Composable
private fun RowScope.ZoneSegment(ms: Long, total: Float, color: Color) {
    if (ms <= 0L) return
    Box(
        Modifier
            .weight(ms / total)
            .fillMaxHeight()
            .background(color),
    )
}

@Composable
fun HeartRateChart(
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    windowMs: Long? = 60_000L,
    lineColor: Color = PulsePalette.neonCyan,
    emptyLabel: String = "Waiting for beats",
) {
    val visible = rememberWindow(points, windowMs)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (visible.size < 2) {
            Text(emptyLabel, color = PulsePalette.muted, textAlign = TextAlign.Center)
            return
        }
        Canvas(Modifier.fillMaxSize()) {
            val minBpm = (visible.minOf { it.bpm } - 8).coerceAtLeast(40)
            val maxBpm = (visible.maxOf { it.bpm } + 8).coerceAtMost(210)
            val spanBpm = (maxBpm - minBpm).coerceAtLeast(10)
            val t0 = visible.first().t
            val t1 = visible.last().t
            val spanT = (t1 - t0).coerceAtLeast(1L)
            fun x(t: Long) = ((t - t0).toFloat() / spanT) * size.width
            fun y(bpm: Int) = size.height - ((bpm - minBpm).toFloat() / spanBpm) * size.height

            val grid = (minBpm / 20 + 1) * 20
            var gridBpm = grid
            while (gridBpm < maxBpm) {
                val gy = y(gridBpm)
                drawLine(
                    color = PulsePalette.stroke.copy(alpha = 0.7f),
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 1.dp.toPx(),
                )
                gridBpm += 20
            }

            val line = Path()
            val fill = Path()
            visible.forEachIndexed { index, point ->
                val px = x(point.t)
                val py = y(point.bpm)
                if (index == 0) {
                    line.moveTo(px, py)
                    fill.moveTo(px, size.height)
                    fill.lineTo(px, py)
                } else {
                    line.lineTo(px, py)
                    fill.lineTo(px, py)
                }
            }
            fill.lineTo(x(visible.last().t), size.height)
            fill.close()
            drawPath(
                path = fill,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.28f), Color.Transparent),
                ),
            )
            drawPath(
                path = line,
                color = lineColor,
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
            visible.filter { it.inWorkout }.forEach { point ->
                drawCircle(
                    color = PulsePalette.magenta,
                    radius = 3.dp.toPx(),
                    center = Offset(x(point.t), y(point.bpm)),
                )
            }
        }
    }
}

@Composable
private fun rememberWindow(points: List<ChartPoint>, windowMs: Long?): List<ChartPoint> {
    if (windowMs == null || points.isEmpty()) return points
    val end = points.last().t
    return points.filter { it.t >= end - windowMs }
}

@Composable
fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            color = PulsePalette.textSecondary,
            fontSize = 12.sp,
            letterSpacing = 1.6.sp,
            fontFamily = RajdhaniFont,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            value,
            color = PulsePalette.text,
            fontSize = 22.sp,
            fontFamily = OrbitronFont,
            fontWeight = FontWeight.Bold,
        )
    }
}

fun zoneTimeLabel(ms: Long): String = formatElapsed(ms)
