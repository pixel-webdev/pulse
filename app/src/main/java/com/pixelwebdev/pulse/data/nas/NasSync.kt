package com.pixelwebdev.pulse.data.nas

import com.pixelwebdev.pulse.data.db.PulseDatabase
import com.pixelwebdev.pulse.data.export.DailyCsvExport
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.domain.HomeDecision
import com.pixelwebdev.pulse.domain.NasUpload
import java.time.LocalDate

class NasSync(
    private val database: PulseDatabase,
    private val settings: SettingsStore,
    private val credentials: NasCredentialStore,
    private val dailyExport: DailyCsvExport,
    private val home: HomeGate,
    private val transfer: SmbTransfer = SmbTransfer(),
    /** Writes buffered samples to the database before the days are read. */
    private val flush: suspend () -> Unit = {},
) {
    suspend fun test(): String {
        gateMessage()?.let { return it }
        val prefs = settings.current()
        val folderError = NasUpload.folderError(prefs.nasFolder)
        if (folderError != null) return folderError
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

    suspend fun sync(today: LocalDate, includeOpenDay: Boolean = true) {
        val prefs = settings.current()
        if (!prefs.nasEnabled) return
        gateMessage()?.let { message ->
            settings.setNasStatus(System.currentTimeMillis(), message)
            return
        }
        val folderError = NasUpload.folderError(prefs.nasFolder)
        if (folderError != null) {
            settings.setNasStatus(System.currentTimeMillis(), folderError)
            return
        }
        val secrets = credentials.read()
        val missing = missingFields(prefs.nasHost, prefs.nasShare, secrets)
        if (missing != null) {
            settings.setNasStatus(System.currentTimeMillis(), missing)
            return
        }
        flush()
        val withData = database.daily().days().mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
        val uploaded = prefs.nasUploadedDays.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()
        val due = NasUpload.daysToUpload(today, withData, uploaded, includeOpenDay)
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

    private suspend fun gateMessage(): String? = when (home.decision()) {
        HomeDecision.ALLOW -> null
        HomeDecision.NOT_CONFIGURED -> "Home Wi-Fi is not set"
        HomeDecision.NOT_HOME -> "Not on the home Wi-Fi"
    }

    private fun missingFields(host: String, share: String, secrets: NasSecrets): String? = when {
        host.isBlank() || share.isBlank() -> "Host and share are required"
        secrets.username.isBlank() || secrets.password.isEmpty() -> "Username and password are required"
        else -> null
    }
}

class NasTransferException(message: String) : Exception(message)
