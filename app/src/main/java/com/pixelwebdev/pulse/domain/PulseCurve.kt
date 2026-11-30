package com.pixelwebdev.pulse.domain

import kotlin.math.exp
import kotlin.math.max

/**
 * Lub-dub scale and glow for one beat. Times are seconds since the beat fired.
 * At or above a 0.40 s period the peaks stay at 70 ms and 230 ms. Faster beats
 * compress that pair so both peaks still fit. The Gaussian formula is the
 * source of truth for the amplitudes.
 */
object PulseCurve {
    fun compression(periodSec: Double): Double =
        if (periodSec >= 0.40) 1.0 else max(periodSec, 0.30) / 0.40

    fun scale(tauSec: Double, periodSec: Double): Double {
        val k = compression(periodSec)
        return 1.0 +
            0.090 * gauss(tauSec, 0.07 * k, 0.042 * k) +
            0.048 * gauss(tauSec, 0.23 * k, 0.034 * k)
    }

    fun glow(tauSec: Double, periodSec: Double): Double {
        val k = compression(periodSec)
        return gauss(tauSec, 0.07 * k, 0.055 * k) +
            0.55 * gauss(tauSec, 0.23 * k, 0.045 * k)
    }

    private fun gauss(t: Double, mu: Double, sig: Double): Double {
        if (sig <= 0.0) return 0.0
        val z = (t - mu) / sig
        return exp(-0.5 * z * z)
    }
}
