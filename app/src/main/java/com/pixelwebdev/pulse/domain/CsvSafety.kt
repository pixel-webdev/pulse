package com.pixelwebdev.pulse.domain

/**
 * CSV cells are quoted, stripped of line breaks, and guarded against spreadsheet
 * formulas. A heart-rate strap can advertise any device name.
 */
object CsvSafety {
    fun field(raw: String): String {
        val singleLine = raw.replace(Regex("[\r\n]+"), " ")
        val first = singleLine.firstOrNull()
        val guarded = if (first != null && first in FORMULA) "'$singleLine" else singleLine
        return "\"" + guarded.replace("\"", "\"\"") + "\""
    }

    private val FORMULA = charArrayOf('=', '+', '-', '@', '\t')
}
