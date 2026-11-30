package com.pixelwebdev.pulse.ui.live

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pixelwebdev.pulse.data.monitor.ConnectionStatus
import com.pixelwebdev.pulse.domain.BeatScheduler
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.SensorContact
import com.pixelwebdev.pulse.domain.ZoneLatch
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

enum class PulseMode {
    Disconnected,
    Connecting,
    Live,
    SignalLost,
}

data class PulseVisual(
    val mode: PulseMode,
    val scale: Float,
    val glowAlpha: Float,
    val bodyAlpha: Float,
    val tint: Color,
    val bpmText: String,
    val bpmMuted: Boolean,
    val zone: HeartRateZone?,
    val percent: Int?,
    val beats: List<BeatScheduler.BeatMark>,
    val nowSec: Double,
    val showSweep: Boolean,
    val pill: String,
    val pillLive: Boolean,
)

@Composable
fun rememberLivePulse(state: LiveUiState): PulseVisual {
    val context = LocalContext.current
    val systemReduced = remember {
        val resolver = context.contentResolver
        val animator = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val transition = Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        animator == 0f || transition == 0f
    }
    val reduced = state.reduceMotion || systemReduced
    val scheduler = remember { BeatScheduler() }
    val latch = remember { ZoneLatch() }
    var frame by remember { mutableStateOf(scheduler.onFrame(0.0)) }
    var nowSec by remember { mutableStateOf(0.0) }
    val sampleKey = state.readingAtMs
    val liveLink = state.simulator || state.connected

    LaunchedEffect(sampleKey, liveLink, state.contact) {
        if (!liveLink) {
            scheduler.reset()
            return@LaunchedEffect
        }
        if (!state.simulator && state.contact == SensorContact.NotDetected) return@LaunchedEffect
        val bpm = state.bpm ?: return@LaunchedEffect
        scheduler.onSample(System.nanoTime() / 1_000_000_000.0, bpm, state.rrMs)
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, reduced) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                withFrameNanos { nanos ->
                    val now = nanos / 1_000_000_000.0
                    nowSec = now
                    frame = scheduler.onFrame(now)
                }
            }
        }
    }

    val mode = when {
        state.simulator -> PulseMode.Live
        state.connection == ConnectionStatus.Reconnecting -> PulseMode.SignalLost
        state.scanning || state.connection == ConnectionStatus.Connecting -> PulseMode.Connecting
        state.connected && state.contact == SensorContact.NotDetected -> PulseMode.SignalLost
        state.connected && frame.signalLost -> PulseMode.SignalLost
        state.connected -> PulseMode.Live
        else -> PulseMode.Disconnected
    }
    val zone = when (mode) {
        PulseMode.Live, PulseMode.SignalLost -> frame.displayBpm?.let { latch.update(it, state.maxHr) }
            ?: latch.current()
        else -> null
    }
    val tintTarget = when (mode) {
        PulseMode.Live, PulseMode.SignalLost -> zone?.color() ?: PulsePalette.magenta
        PulseMode.Connecting -> PulsePalette.cyan
        PulseMode.Disconnected -> PulsePalette.magenta
    }
    val tint = rememberZoneColor(tintTarget, reducedMotion = reduced || mode != PulseMode.Live)
    val breath = idleBreath(nowSec, if (mode == PulseMode.Connecting) 1.2 else 3.75)
    val scale = when {
        reduced -> 1f
        mode == PulseMode.Live -> frame.scale.toFloat()
        mode == PulseMode.Disconnected || mode == PulseMode.SignalLost -> 1f + 0.03f * breath
        else -> 1f
    }
    val glowAlpha = when {
        reduced && mode == PulseMode.Live -> 0.2f
        reduced -> 0f
        mode == PulseMode.Live -> (0.15 + 0.85 * frame.glow.coerceIn(0.0, 1.0)).toFloat()
        mode == PulseMode.Connecting -> 0.2f + 0.45f * breath
        else -> 0f
    }
    val bodyAlpha = when (mode) {
        PulseMode.Live -> 1f
        PulseMode.SignalLost -> 0.55f
        else -> 0.6f
    }
    val bpmValue = frame.displayBpm?.roundToInt()
    val showNumber = mode == PulseMode.Live || mode == PulseMode.SignalLost
    return PulseVisual(
        mode = mode,
        scale = scale,
        glowAlpha = glowAlpha,
        bodyAlpha = bodyAlpha,
        tint = tint,
        bpmText = if (showNumber && bpmValue != null) bpmValue.toString() else "--",
        bpmMuted = mode != PulseMode.Live,
        zone = if (mode == PulseMode.Live || mode == PulseMode.SignalLost) zone else null,
        percent = if (showNumber && bpmValue != null && state.maxHr > 0) {
            bpmValue * 100 / state.maxHr
        } else {
            null
        },
        beats = frame.beats,
        nowSec = nowSec,
        showSweep = mode == PulseMode.Live && !reduced,
        pill = when {
            mode == PulseMode.Live -> "CONNECTED"
            mode == PulseMode.Connecting -> "CONNECTING"
            state.connection == ConnectionStatus.Reconnecting -> "RECONNECTING"
            mode == PulseMode.SignalLost -> "SIGNAL LOST"
            else -> "DISCONNECTED"
        },
        pillLive = mode == PulseMode.Live || mode == PulseMode.Connecting ||
            state.connection == ConnectionStatus.Reconnecting,
    )
}

@Composable
private fun rememberZoneColor(target: Color, reducedMotion: Boolean): Color {
    var displayed by remember { mutableStateOf(target) }
    LaunchedEffect(target, reducedMotion) {
        val from = displayed
        val durationNs = if (reducedMotion) 150_000_000L else 600_000_000L
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val u = ((now - start).toFloat() / durationNs.toFloat()).coerceIn(0f, 1f)
            val smooth = u * u * (3f - 2f * u)
            displayed = lerp(from, target, smooth)
            if (u >= 1f) break
        }
    }
    return displayed
}

private fun idleBreath(nowSec: Double, periodSec: Double): Float {
    if (periodSec <= 0.0) return 0f
    val phase = (nowSec / periodSec) * 2.0 * PI
    return (0.5 * (1.0 - cos(phase))).toFloat()
}
