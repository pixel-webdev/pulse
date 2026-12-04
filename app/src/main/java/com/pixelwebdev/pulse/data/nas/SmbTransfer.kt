package com.pixelwebdev.pulse.data.nas

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.pixelwebdev.pulse.domain.NasUpload
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.TimeUnit

class SmbTarget(
    val host: String,
    val share: String,
    val folder: String,
)

/**
 * SMB session used for the connection test and for overwriting a day's CSV.
 * Failures are turned into short status text that does not include secrets.
 */
class SmbTransfer {
    fun test(target: SmbTarget, secrets: NasSecrets) {
        withShare(target, secrets) { share ->
            ensureFolders(share, target.folder)
        }
    }

    fun upload(target: SmbTarget, secrets: NasSecrets, remotePath: String, bytes: ByteArray) {
        withShare(target, secrets) { share ->
            ensureFolders(share, target.folder)
            share.openFile(
                remotePath,
                EnumSet.of(AccessMask.GENERIC_WRITE),
                null,
                EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                null,
            ).use { file ->
                file.write(bytes, 0)
            }
        }
    }

    private fun ensureFolders(share: DiskShare, folder: String) {
        NasUpload.folderSegments(folder).forEach { path ->
            if (!share.folderExists(path)) share.mkdir(path)
        }
    }

    private inline fun withShare(target: SmbTarget, secrets: NasSecrets, block: (DiskShare) -> Unit) {
        val config = SmbConfig.builder()
            .withTimeout(20, TimeUnit.SECONDS)
            .withSoTimeout(20, TimeUnit.SECONDS)
            .withSigningRequired(true)
            .withEncryptData(true)
            .build()
        val password = secrets.password.toCharArray()
        SMBClient(config).use { client ->
            val connection = client.connect(target.host.trim())
            try {
                val domain = secrets.domain.trim().ifBlank { null }
                val session = connection.authenticate(
                    AuthenticationContext(secrets.username.trim(), password, domain),
                )
                try {
                    val share = session.connectShare(target.share.trim())
                    try {
                        if (share !is DiskShare) error("Share is not a disk")
                        block(share)
                    } finally {
                        share.close()
                    }
                } finally {
                    session.close()
                }
            } finally {
                password.fill('\u0000')
                connection.close()
            }
        }
    }
}

fun describeNasFailure(error: Throwable): String {
    val status = (error as? SMBApiException)?.status?.name
    return when {
        error is UnknownHostException -> "Could not reach the host"
        error is SocketTimeoutException -> "The NAS did not respond in time"
        error is ConnectException -> "Could not connect to the host"
        status == "STATUS_LOGON_FAILURE" -> "Sign-in was rejected"
        status == "STATUS_BAD_NETWORK_NAME" -> "The share was not found"
        status == "STATUS_ACCESS_DENIED" -> "The share refused access"
        status == "STATUS_OBJECT_NAME_NOT_FOUND" -> "The folder was not found"
        status != null -> "The NAS returned $status"
        else -> "Could not reach the NAS"
    }
}
