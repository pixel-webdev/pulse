package com.pixelwebdev.pulse.data.nas

import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.data.export.DailyCsvExport
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.domain.NasUpload
import java.time.LocalDate

class NasSync(
    private val database: PulseDatabase,
    private val settings: SettingsStore,
    private val credentials: NasCredentialStore,
    private val dailyExport: DailyCsvExport,
    private val transfer: SmbTransfer = SmbTransfer(),
) {
    suspend fun test(): String {
        val prefs = settings.current()
        val secrets = credentials.read()
        val missing = missingFields(prefs.nasHost, prefs.nasShare, secrets)
        if (missing != null) return missing
        return try {
            transfer.test(SmbTarget(prefs.nasHost, prefs.nasShare, prefs.nasFolder), secrets)
            "Connected"
        } catch (error: Exception) {
            describeNasFailure(error)
        }
    }

    suspend fun sync(today: LocalDate) {
        val prefs = settings.current()
        if (!prefs.nasEnabled) return
        val secrets = credentials.read()
        val missing = missingFields(prefs.nasHost, prefs.nasShare, secrets)
        if (missing != null) {
            settings.setNasStatus(System.currentTimeMillis(), missing)
            return
        }
        val withData = database.daily().days().mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
        val uploaded = prefs.nasUploadedDays.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()
        val due = NasUpload.daysToUpload(today, withData, uploaded)
        if (due.isEmpty()) {
            settings.setNasStatus(System.currentTimeMillis(), "Nothing new to upload")
            return
        }
        val target = SmbTarget(prefs.nasHost, prefs.nasShare, prefs.nasFolder)
        val age = prefs.age
        var completed = uploaded
        try {
            for (day in due) {
                val csv = dailyExport.renderDay(day, age)
                val path = NasUpload.remotePath(prefs.nasFolder, day)
                transfer.upload(target, secrets, path, csv.toByteArray(Charsets.UTF_8))
                completed = NasUpload.markUploaded(today, listOf(day), completed)
                settings.setNasUploadedDays(completed)
            }
            val label = if (due.size == 1) "Uploaded 1 day" else "Uploaded ${due.size} days"
            settings.setNasStatus(System.currentTimeMillis(), label)
        } catch (error: Exception) {
            settings.setNasStatus(System.currentTimeMillis(), describeNasFailure(error))
            throw NasTransferException(describeNasFailure(error))
        }
    }

    private fun missingFields(host: String, share: String, secrets: NasSecrets): String? = when {
        host.isBlank() || share.isBlank() -> "Host and share are required"
        secrets.username.isBlank() || secrets.password.isEmpty() -> "Username and password are required"
        else -> null
    }
}

class NasTransferException(message: String) : Exception(message)
