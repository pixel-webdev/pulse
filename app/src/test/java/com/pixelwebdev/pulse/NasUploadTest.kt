package com.pixelwebdev.pulse

import com.pixelwebdev.pulse.domain.LogExport
import com.pixelwebdev.pulse.domain.NasUpload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NasUploadTest {
    private val today = LocalDate.of(2026, 12, 4)

    @Test
    fun fileNameMatchesTheLocalDailyCsv() {
        assertEquals(LogExport.fileName(today), NasUpload.fileName(today))
        assertEquals("pulse-2026-12-04.csv", NasUpload.fileName(today))
    }

    @Test
    fun catchUpSendsMissedDaysAndTodaysPartial() {
        val data = (1..4).map { LocalDate.of(2026, 12, it) }
        val uploaded = setOf(LocalDate.of(2026, 12, 1))
        assertEquals(
            listOf(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3), today),
            NasUpload.daysToUpload(today, data, uploaded),
        )
    }

    @Test
    fun severalMissedDaysAreOrderedAndTodayIsOmittedWhenEmpty() {
        val data = listOf(
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 2),
            LocalDate.of(2026, 12, 3),
        )
        assertEquals(
            data,
            NasUpload.daysToUpload(today, data, emptySet()),
        )
    }

    @Test
    fun completedDaysDropOutAfterTheyAreMarked() {
        val data = (1..4).map { LocalDate.of(2026, 12, it) }
        val due = NasUpload.daysToUpload(today, data, emptySet())
        val marked = NasUpload.markUploaded(today, due, emptySet())
        assertEquals(
            setOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3)),
            marked,
        )
        assertFalse(today in marked)
        assertEquals(listOf(today), NasUpload.daysToUpload(today, data, marked))
    }

    @Test
    fun todayIsUploadedAgainEvenIfItWasRecordedByMistake() {
        val data = listOf(LocalDate.of(2026, 12, 3), today)
        val due = NasUpload.daysToUpload(today, data, setOf(LocalDate.of(2026, 12, 3), today))
        assertEquals(listOf(today), due)
    }

    @Test
    fun remotePathKeepsTheSameFileNameUnderTheFolder() {
        assertEquals(
            "Backups\\Pulse\\pulse-2026-12-04.csv",
            NasUpload.remotePath("Backups/Pulse", today),
        )
        assertEquals(
            listOf("Backups", "Backups\\Pulse"),
            NasUpload.folderSegments("Backups/Pulse"),
        )
        assertTrue(NasUpload.folderSegments("  ").isEmpty())
    }
}
