package com.pixelwebdev.pulse

import com.pixelwebdev.pulse.domain.LogExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime

class LogExportTest {
    private val today = LocalDate.of(2026, 12, 4)

    @Test
    fun fileNameIsPulseAndIsoDate() {
        assertEquals("pulse-2026-12-04.csv", LogExport.fileName(today))
        assertEquals("pulse-2026-01-09.csv", LogExport.fileName(LocalDate.of(2026, 1, 9)))
    }

    @Test
    fun catchUpSkipsTodayAndAlreadyExportedDays() {
        val data = listOf(
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 2),
            LocalDate.of(2026, 12, 3),
            today,
        )
        assertEquals(
            listOf(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3)),
            LogExport.daysToCatchUp(today, data, lastExported = LocalDate.of(2026, 12, 1)),
        )
    }

    @Test
    fun catchUpAfterSeveralMissedMidnightsExportsEveryCompletedDay() {
        val data = (1..5).map { LocalDate.of(2026, 12, it) } + today
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 2),
                LocalDate.of(2026, 12, 3),
            ),
            LogExport.daysToCatchUp(today, data, lastExported = null),
        )
        assertEquals(
            listOf(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 5)),
            LogExport.daysToCatchUp(
                today = LocalDate.of(2026, 12, 6),
                daysWithData = listOf(
                    LocalDate.of(2026, 12, 1),
                    LocalDate.of(2026, 12, 2),
                    LocalDate.of(2026, 12, 5),
                ),
                lastExported = LocalDate.of(2026, 12, 1),
            ),
        )
    }

    @Test
    fun catchUpIsEmptyOnceYesterdayWasWritten() {
        val due = LogExport.daysToCatchUp(
            today = today,
            daysWithData = listOf(LocalDate.of(2026, 12, 3), today),
            lastExported = LocalDate.of(2026, 12, 3),
        )
        assertTrue(due.isEmpty())
    }

    @Test
    fun rewriteSameDayOverwritesThatFile() {
        val files = linkedMapOf<String, String>()
        val day = LocalDate.of(2026, 12, 3)
        LogExport.writeReplacing(files, day, "first")
        LogExport.writeReplacing(files, day, "second")
        LogExport.writeReplacing(files, today, "today")
        assertEquals(2, files.size)
        assertEquals("second", files["pulse-2026-12-03.csv"])
        assertEquals("today", files["pulse-2026-12-04.csv"])
    }

    @Test
    fun reRunBeforeCursorAdvancesUsesTheSameNames() {
        val data = listOf(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 3), today)
        val first = LogExport.daysToCatchUp(today, data, lastExported = null)
        val second = LogExport.daysToCatchUp(today, data, lastExported = null)
        val files = linkedMapOf<String, String>()
        first.forEach { LogExport.writeReplacing(files, it, "old-${it}") }
        second.forEach { LogExport.writeReplacing(files, it, "new-${it}") }
        assertEquals(first.map(LogExport::fileName), second.map(LogExport::fileName))
        assertEquals(first.size, files.size)
        assertEquals("new-2026-12-03", files["pulse-2026-12-03.csv"])
    }

    @Test
    fun delayReachesTheNextMidnightAndNotZeroAtMidnight() {
        val zone = ZoneOffset.UTC
        val evening = ZonedDateTime.of(2026, 12, 4, 23, 0, 0, 0, zone)
        assertEquals(3_600_000L, LogExport.millisUntilNextMidnight(evening))
        val midnight = ZonedDateTime.of(2026, 12, 4, 0, 0, 0, 0, zone)
        assertEquals(86_400_000L, LogExport.millisUntilNextMidnight(midnight))
    }

    @Test
    fun folderLabelDropsTheVolumePrefix() {
        assertEquals("Documents › PULSE", LogExport.folderLabel("primary:Documents/PULSE"))
        assertEquals("Selected folder", LogExport.folderLabel("primary:"))
    }
}
