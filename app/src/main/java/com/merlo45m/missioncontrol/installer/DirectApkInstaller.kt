package com.merlo45m.missioncontrol.installer

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class DirectApkInstaller(private val context: Context) {

    sealed interface InstallResult {
        data class Success(val packageName: String) : InstallResult
        data class Failure(val error: String) : InstallResult
        data class PendingUserAction(val intent: Intent) : InstallResult
    }

    private companion object {
        const val PACKAGE_NAME = "com.merlo45m.missioncontrol"
        const val INSTALL_TIMEOUT_MS = 5 * 60 * 1000L
        const val BUFFER_SIZE = 64 * 1024
    }

    /**
     * Streams the artifact ZIP from [apkStream], extracts the .apk entry, and
     * writes it into a PackageInstaller session without staging the APK or the
     * ZIP on disk. Waits for the actual install result (or the confirmation
     * pending intent) instead of reporting success after commit.
     */
    suspend fun installApkFromStream(
        apkStream: ByteReadChannel,
        activity: Activity,
        requestCode: Int = 1234
    ): InstallResult = withContext(Dispatchers.IO) {
        val packageInstaller = context.packageManager.packageInstaller
        if (!context.packageManager.canRequestPackageInstalls()) {
            return@withContext InstallResult.Failure("Allow installation from this source in settings")
        }
        val sessionParams = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        sessionParams.setAppPackageName(PACKAGE_NAME)

        val sessionId = try {
            packageInstaller.createSession(sessionParams)
        } catch (e: Exception) {
            return@withContext InstallResult.Failure("Failed to create install session: ${e.message}")
        }

        val session = try {
            packageInstaller.openSession(sessionId)
        } catch (e: Exception) {
            return@withContext InstallResult.Failure("Failed to open install session: ${e.message}")
        }

        val result = CompletableDeferred<InstallResult>()
        val callback = object : PackageInstaller.SessionCallback() {
            override fun onCreated(callbackSessionId: Int) {
            }

            override fun onBadgingChanged(callbackSessionId: Int) {
            }

            override fun onActiveChanged(callbackSessionId: Int, active: Boolean) {
            }

            override fun onProgressChanged(callbackSessionId: Int, progress: Float) {
            }

            override fun onFinished(callbackSessionId: Int, success: Boolean) {
                if (callbackSessionId != sessionId) return
                if (success) {
                    result.complete(InstallResult.Success(PACKAGE_NAME))
                } else {
                    result.complete(InstallResult.Failure("Install failed"))
                }
            }
        }

        var output: OutputStream? = null
        try {
            packageInstaller.registerSessionCallback(callback)

            // Pump the ZIP stream into a pipe so java.util.zip can parse it while
            // the channel stays in flight; nothing is buffered to disk.
            val pipeIn = PipedInputStream(BUFFER_SIZE)
            val pipeOut = PipedOutputStream(pipeIn)
            val pumpScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val pump = pumpScope.launch {
                try {
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = apkStream.readAvailable(buffer)
                        if (read < 0) break
                        pipeOut.write(buffer, 0, read)
                    }
                } finally {
                    runCatching { pipeOut.close() }
                }
            }

            try {
                val zip = ZipInputStream(pipeIn)
                val apkEntry = findApkEntry(zip)
                if (apkEntry == null) {
                    result.complete(InstallResult.Failure("No APK found in ZIP stream"))
                    return@withContext InstallResult.Failure("No APK found in ZIP stream")
                }

                output = session.openWrite("base.apk", 0, apkEntry.size)
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = zip.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                output.flush()
                session.fsync(output)
                output.close()
                output = null

                val pendingIntent = PendingIntent.getActivity(
                    context,
                    requestCode,
                    Intent(context, activity.javaClass).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                session.commit(pendingIntent.intentSender)
            } finally {
                runCatching { pipeOut.close() }
                runCatching { pipeIn.close() }
                pumpScope.cancel()
                runCatching { pump.join() }
            }

            val installResult = withTimeoutOrNull(INSTALL_TIMEOUT_MS) { result.await() }
                ?: return@withContext InstallResult.Failure("Timed out waiting for installation confirmation")
            installResult
        } catch (e: Exception) {
            runCatching { session.close() }
            InstallResult.Failure("Install failed: ${e.message}")
        } finally {
            runCatching { output?.close() }
            runCatching { session.close() }
            packageInstaller.unregisterSessionCallback(callback)
        }
    }

    private fun findApkEntry(zip: ZipInputStream): ZipEntry? {
        while (true) {
            val entry = zip.nextEntry ?: return null
            if (entry.name.endsWith(".apk", ignoreCase = true)) return entry
        }
    }
}