package com.merlo45m.missioncontrol.installer

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.core.readBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class DirectApkInstaller(private val context: Context) {

    sealed interface InstallResult {
        data class Success(val packageName: String) : InstallResult
        data class Failure(val error: String) : InstallResult
        data class PendingUserAction(val intent: Intent) : InstallResult
    }

    suspend fun installApkFromStream(
        apkStream: ByteReadChannel,
        activity: Activity,
        requestCode: Int = 1234
    ): InstallResult = withContext(Dispatchers.IO) {
        val packageInstaller = context.packageManager.packageInstaller
        val sessionParams = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        sessionParams.setAppPackageName("com.merlo45m.missioncontrol")

        var sessionId: Int
        try {
            sessionId = packageInstaller.createSession(sessionParams)
        } catch (e: IOException) {
            return@withContext InstallResult.Failure("Failed to create install session: ${e.message}")
        }

        val session = packageInstaller.openSession(sessionId)
        var outputStream: OutputStream? = null
        var zipInputStream: ZipInputStream? = null

        try {
            outputStream = session.openWrite("base.apk", 0, -1)

            // Read all bytes from channel and convert to InputStream
            val bytes = apkStream.readBytes()
            zipInputStream = ZipInputStream(ByteArrayInputStream(bytes))

            var entry: ZipEntry? = zipInputStream.nextEntry
            while (entry != null) {
                if (entry.name.endsWith(".apk") || entry.name == "base.apk") {
                    val buffer = ByteArray(8192)
                    var len = zipInputStream.read(buffer)
                    while (len > 0) {
                        outputStream.write(buffer, 0, len)
                        len = zipInputStream.read(buffer)
                    }
                    break
                }
                entry = zipInputStream.nextEntry
            }

            if (entry == null) {
                return@withContext InstallResult.Failure("No APK found in ZIP stream")
            }

            outputStream.flush()
            session.fsync(outputStream)
            outputStream.close()
            outputStream = null

            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                Intent(context, activity.javaClass).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            session.commit(pendingIntent.intentSender)
            return@withContext InstallResult.Success("com.merlo45m.missioncontrol")

        } catch (e: Exception) {
            return@withContext InstallResult.Failure("Install failed: ${e.message}")
        } finally {
            try {
                outputStream?.close()
            } catch (_: Exception) {}
            try {
                zipInputStream?.close()
            } catch (_: Exception) {}
            try {
                session.close()
            } catch (_: Exception) {}
        }
    }
}