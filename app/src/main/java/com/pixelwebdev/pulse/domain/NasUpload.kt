package com.pixelwebdev.pulse.domain

import java.time.LocalDate

/**
 * Which daily CSVs to push to the NAS, and how the remote path is built.
 * File names stay `pulse-YYYY-MM-DD.csv`, the same names used on the phone.
 * A completed day is recorded only after it has been uploaded.
 * Today is always sent again when it has samples, because that file is still growing.
 */
object NasUpload {
    fun fileName(day: LocalDate): String = LogExport.fileName(day)

    fun daysToUpload(
        today: LocalDate,
        daysWithData: Collection<LocalDate>,
        uploadedComplete: Set<LocalDate>,
    ): List<LocalDate> {
        val missed = daysWithData.filter { day -> day < today && day !in uploadedComplete }
        val partialToday = if (today in daysWithData) listOf(today) else emptyList()
        return (missed + partialToday).distinct().sorted()
    }

    /** Only days that have already ended become "uploaded". Today stays open. */
    fun markUploaded(
        today: LocalDate,
        sent: Collection<LocalDate>,
        already: Set<LocalDate>,
    ): Set<LocalDate> = already + sent.filter { it < today }

    fun remotePath(folder: String, day: LocalDate): String {
        val dir = folderSegments(folder).lastOrNull().orEmpty()
        val name = fileName(day)
        return if (dir.isEmpty()) name else "$dir\\$name"
    }

    /** Reject traversal and absolute paths. An empty folder means the share root. */
    fun folderError(folder: String): String? {
        val trimmed = folder.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith('/') || trimmed.startsWith('\\') || trimmed.contains(':')) {
            return "Folder must be a relative path"
        }
        if (trimmed.split('/', '\\').any { it == ".." }) return "Folder cannot contain .."
        return null
    }

    /** Cumulative SMB directories, parents first, so a missing tree can be created in order. */
    fun folderSegments(folder: String): List<String> {
        val parts = folder.split('/', '\\').filter { it.isNotBlank() }
        val built = mutableListOf<String>()
        parts.forEach { part ->
            built += if (built.isEmpty()) part else built.last() + "\\" + part
        }
        return built
    }
}
