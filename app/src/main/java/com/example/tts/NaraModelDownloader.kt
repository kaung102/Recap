package com.example.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import android.content.Context
import kotlinx.coroutines.delay

data class VoiceDownloadProgress(
    val voiceId: String,
    val currentFile: String,
    val fileIndex: Int,
    val totalFiles: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val overallDownloadedBytes: Long = downloadedBytes,
    val overallTotalBytes: Long = totalBytes,
) {
    val overallFraction: Float
        get() {
            if (overallTotalBytes > 0L) {
                return (overallDownloadedBytes.toFloat() / overallTotalBytes.toFloat()).coerceIn(0f, 1f)
            }
            val fileShare = 1f / totalFiles.coerceAtLeast(1)
            val currentFrac = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
            return (((fileIndex - 1) * fileShare) + (currentFrac * fileShare)).coerceIn(0f, 1f)
        }
}

class NaraModelDownloader(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val requiredFiles = listOf("voice.json", "encoder.onnx", "decoder.onnx")

    fun openAsset(assetPath: String): InputStream = context.assets.open(assetPath)

    fun voiceDir(voiceId: String): File = File(context.filesDir, "nara_voices/$voiceId")

    fun isVoiceInstalled(voiceId: String): Boolean {
        val dir = voiceDir(voiceId)
        return requiredFiles.all { name ->
            val f = File(dir, name)
            f.exists() && f.length() > 16L
        }
    }

    fun getVoiceDiskSizeBytes(voiceId: String): Long {
        val dir = voiceDir(voiceId)
        if (!dir.exists()) return 0L
        return requiredFiles.sumOf { File(dir, it).takeIf { f -> f.exists() }?.length() ?: 0L }
    }

    fun deleteVoice(voiceId: String) {
        voiceDir(voiceId).deleteRecursively()
    }

    suspend fun downloadVoice(
        profile: VoiceProfile,
        onProgress: (VoiceDownloadProgress) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = voiceDir(profile.id).apply { mkdirs() }
        val estimatedTotalPackBytes = requiredFiles.sumOf { profile.expectedFileBytes(it) }
            .coerceAtLeast(1L)
        var completedBytesBeforeFile = 0L

        requiredFiles.forEachIndexed { idx, fileName ->
            currentCoroutineContext().ensureActive()
            val target = File(dir, fileName)
            if (target.exists() && target.length() > 16L) {
                val len = target.length()
                completedBytesBeforeFile += len
                onProgress(
                    VoiceDownloadProgress(
                        voiceId = profile.id,
                        currentFile = fileName,
                        fileIndex = idx + 1,
                        totalFiles = requiredFiles.size,
                        downloadedBytes = len,
                        totalBytes = len,
                        overallDownloadedBytes = completedBytesBeforeFile,
                        overallTotalBytes = maxOf(estimatedTotalPackBytes, completedBytesBeforeFile),
                    )
                )
                return@forEachIndexed
            }

            val partFile = File(dir, "$fileName.part")
            val urls = profile.mirrorUrls(fileName)
            var lastError: Throwable? = null
            var downloadedOk = false
            val expectedFileBytes = profile.expectedFileBytes(fileName)

            for (url in urls) {
                if (downloadedOk) break
                for (attempt in 0 until 2) {
                    currentCoroutineContext().ensureActive()
                    try {
                        val existingBytes = if (partFile.exists()) partFile.length() else 0L
                        val reqBuilder = Request.Builder()
                            .url(url)
                            .header("User-Agent", "Mozilla/5.0 RecapStudioAndroid/2.1")
                            .header("Accept", "*/*")
                        if (existingBytes > 0L) {
                            reqBuilder.header("Range", "bytes=$existingBytes-")
                        }

                        client.newCall(reqBuilder.build()).execute().use { response ->
                            if (response.code == 416) {
                                // Already completely downloaded
                                downloadedOk = true
                                return@use
                            }
                            if (!response.isSuccessful && response.code != 206) {
                                error("HTTP ${response.code}")
                            }
                            val isResume = response.code == 206 && existingBytes > 0L
                            val body = response.body ?: error("Empty download body")
                            val contentLen = body.contentLength()
                            val totalFileBytes = when {
                                isResume && contentLen > 0L -> existingBytes + contentLen
                                contentLen > 0L -> contentLen
                                else -> expectedFileBytes
                            }
                            val overallTotal = maxOf(
                                estimatedTotalPackBytes,
                                completedBytesBeforeFile + totalFileBytes,
                            )

                            var downloaded = if (isResume) existingBytes else 0L
                            val buf = ByteArray(256 * 1024)
                            var lastEmitTime = 0L

                            body.byteStream().use { input ->
                                FileOutputStream(partFile, isResume).use { output ->
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val read = input.read(buf)
                                        if (read <= 0) break
                                        output.write(buf, 0, read)
                                        downloaded += read
                                        val now = System.currentTimeMillis()
                                        if (now - lastEmitTime >= 100L || downloaded >= totalFileBytes) {
                                            lastEmitTime = now
                                            onProgress(
                                                VoiceDownloadProgress(
                                                    voiceId = profile.id,
                                                    currentFile = fileName,
                                                    fileIndex = idx + 1,
                                                    totalFiles = requiredFiles.size,
                                                    downloadedBytes = downloaded,
                                                    totalBytes = totalFileBytes,
                                                    overallDownloadedBytes = completedBytesBeforeFile + downloaded,
                                                    overallTotalBytes = overallTotal,
                                                )
                                            )
                                        }
                                    }
                                    output.flush()
                                }
                            }
                            if (partFile.length() <= 16L) {
                                error("Downloaded file was empty")
                            }
                            downloadedOk = true
                        }
                        if (downloadedOk) break
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e
                        if (attempt == 0) {
                            delay(800L)
                        }
                    }
                }
            }

            if (!downloadedOk) {
                val reason = lastError?.localizedMessage?.takeIf { it.isNotBlank() } ?: "connection failed"
                error("အသံဖိုင် ($fileName) ဒေါင်းလုဒ်မရပါ ($reason)။ အင်တာနက်လိုင်း စစ်ပြီး ပြန်စမ်းပေးပါ။")
            }

            if (target.exists()) target.delete()
            if (!partFile.renameTo(target)) {
                partFile.copyTo(target, overwrite = true)
                partFile.delete()
            }
            completedBytesBeforeFile += target.length()
        }
        dir
    }
}
