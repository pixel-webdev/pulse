package com.pixelwebdev.pulse.domain

import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

enum class LogDestination {
    APP,
    FOLDER,
}

/**
 * Pure rules for copying a day's CSV out of the database.
 * The database stays the source of truth. These functions only decide
 * the file name, which completed days a late run still owes, and that
 * writing a day again replaces that day's file.
 */
object LogExport {
    fun fileName(day: LocalDate): String = "pulse-$day.csv"

    /**
     * Completed local days that still need a file.
     * [today] is excluded: the midnight job writes the previous day, and
     * today is still open. Days on or before [lastExported] were already
     * written. A null [lastExported] means every completed day with data
     * is due, which is how a phone that was off across several midnights
     * catches up on the next run.
     */
    fun daysToCatchUp(
        today: LocalDate,
        daysWithData: Collection<LocalDate>,
        lastExported: LocalDate?,
    ): List<LocalDate> =
        daysWithData
            .asSequence()
            .filter { it < today }
            .filter { lastExported == null || it > lastExported }
            .distinct()
            .sorted()
            .toList()

    /**
     * Delay until the next local midnight. Exact alarms are not used.
     * At midnight itself the next run is a full day later, so a job that
     * just finished does not schedule itself again immediately.
     */
    fun millisUntilNextMidnight(now: ZonedDateTime): Long {
        val next = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        return Duration.between(now, next).toMillis().coerceAtLeast(0L)
    }

    /** The same day always maps to one name, so a later write replaces the earlier one. */
    fun writeReplacing(files: MutableMap<String, String>, day: LocalDate, csv: String) {
        files[fileName(day)] = csv
    }

    /**
     * `primary:Documents/PULSE` becomes `Documents › PULSE`.
     * The volume prefix before the first colon is dropped.
     */
    fun folderLabel(treeDocumentId: String): String {
        val path = treeDocumentId.substringAfter(':', treeDocumentId)
        val parts = path.split('/').filter { it.isNotBlank() }
        return if (parts.isEmpty()) "Selected folder" else parts.joinToString(" › ")
    }
}
