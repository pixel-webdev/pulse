package com.pixelwebdev.pulse.domain

/** Debug screenshot names. Rejects paths, traversal, and anything that is not a plain file stem. */
object CaptureNames {
    private val SAFE = Regex("[A-Za-z0-9_-]{1,64}")

    fun safe(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        if (raw != raw.trim()) return null
        if (!SAFE.matches(raw)) return null
        return raw
    }
}
