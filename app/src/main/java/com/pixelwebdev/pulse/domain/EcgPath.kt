package com.pixelwebdev.pulse.domain

/**
 * Samples the unit PQRST in `ecg-line.svg` (viewBox 0..1000 by 0..400,
 * baseline y = 280, R peak toward smaller y).
 */
object EcgPath {
    fun pointsFromSvg(svg: String): List<Pair<Float, Float>> {
        val path = Regex("""\bd="([^"]+)"""").find(svg)?.groupValues?.get(1) ?: return emptyList()
        val numbers = Regex("""-?\d+(?:\.\d+)?""").findAll(path).map { it.value.toFloat() }.toList()
        return numbers.chunked(2).mapNotNull { pair ->
            if (pair.size == 2) pair[0] to pair[1] else null
        }
    }

    fun yAt(points: List<Pair<Float, Float>>, x: Float): Float {
        if (points.isEmpty()) return 280f
        if (x <= points.first().first) return points.first().second
        if (x >= points.last().first) return points.last().second
        var low = 0
        var high = points.lastIndex
        while (low + 1 < high) {
            val mid = (low + high) ushr 1
            if (points[mid].first <= x) low = mid else high = mid
        }
        val left = points[low]
        val right = points[high]
        val span = right.first - left.first
        val t = if (span == 0f) 0f else (x - left.first) / span
        return left.second + (right.second - left.second) * t
    }
}
