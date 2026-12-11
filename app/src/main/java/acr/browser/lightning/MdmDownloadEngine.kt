

package acr.browser.lightning.mdm

import acr.browser.lightning.R
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.MediaScannerConnection
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

data class ProbeResult(
    val finalUrl: String,
    val fileName: String,
    val contentLength: Long,
    val mimeType: String,
)

class MdmDownloadEngine(
    private val context: Context,
    private val onProgress: (id: String, downloaded: Long, total: Long, speedBps: Long) -> Unit,
    private val onCompleted: (id: String, totalBytes: Long, savedPath: String) -> Unit,
    private val onError: (id: String, message: String) -> Unit,
    private val onPermissionRequired: (id: String) -> Unit,
    private val onFloatProgress: (pct: Int, titleLine: String, statsLine: String) -> Unit,
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val jobs = ConcurrentHashMap<String, Job>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val activeCount = AtomicInteger(0)

    private val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MDM:DownloadWakeLock")?.apply {
        setReferenceCounted(false)
    }

    @Suppress("DEPRECATION")
    private val wifiLock = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
        ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MDM:WifiLock")
        ?.apply { setReferenceCounted(false) }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notifManager != null) {
            val ch = NotificationChannel(
                NOTIF_CHANNEL_ID,
                "تنزيلات المدير (MDM)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                setShowBadge(true)
            }
            notifManager.createNotificationChannel(ch)
        }
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            true
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
    fun getMdmDownloadDir(): File {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return File(downloads, "MDM").apply { if (!exists()) mkdirs() }
    }

    private fun acquireLocks() {
        activeCount.incrementAndGet()
        runCatching { if (wakeLock?.isHeld == false) wakeLock.acquire(2 * 60 * 60 * 1000L) }
        runCatching { if (wifiLock?.isHeld == false) wifiLock.acquire() }
    }

    private fun releaseLocksIfIdle() {
        if (activeCount.decrementAndGet() <= 0) {
            activeCount.set(0)
            runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            runCatching { if (wifiLock?.isHeld == true) wifiLock.release() }
        }
    }

    suspend fun probeUrl(rawUrl: String, referer: String?): ProbeResult = withContext(Dispatchers.IO) {
        val cookie = runCatching { CookieManager.getInstance().getCookie(rawUrl) }.getOrNull().orEmpty()
        var finalUrl = rawUrl
        var contentType = ""
        var contentDisposition = ""
        var contentLength = -1L
        var peekBytes = ByteArray(0)

        runCatching {
            val headReq = Request.Builder()
                .url(rawUrl)
                .head()
                .applyCommonHeaders(cookie, referer)
                .build()
            client.newCall(headReq).execute().use { resp ->
                finalUrl = resp.request.url.toString()
                contentType = resp.header("Content-Type").orEmpty()
                contentDisposition = resp.header("Content-Disposition").orEmpty()
                contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            }
        }

        val initialName = resolveBestFileName(finalUrl, contentDisposition, contentType, ByteArray(0))
        val ext = initialName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val needsPeek = contentLength <= 0L ||
            ext.isEmpty() ||
            ext == "bin" ||
            isGenericBinaryMime(contentType)

        if (needsPeek) {
            runCatching {
                val rangeReq = Request.Builder()
                    .url(finalUrl)
                    .get()
                    .addHeader("Range", "bytes=0-8191")
                    .applyCommonHeaders(cookie, referer)
                    .build()
                client.newCall(rangeReq).execute().use { resp ->
                    finalUrl = resp.request.url.toString()
                    if (contentType.isBlank()) contentType = resp.header("Content-Type").orEmpty()
                    if (contentDisposition.isBlank()) contentDisposition = resp.header("Content-Disposition").orEmpty()

                    val contentRange = resp.header("Content-Range").orEmpty()
                    val totalFromRange = contentRange.substringAfterLast('/', "").toLongOrNull()
                    if (totalFromRange != null && totalFromRange > 0L) {
                        contentLength = totalFromRange
                    } else if (contentLength <= 0L) {
                        val cl = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        if (cl > 0L && resp.code == 200) contentLength = cl
                    }

                    val buf = ByteArrayOutputStream()
                    val input = resp.body.byteStream()
                    val temp = ByteArray(2048)
                    var totalRead = 0
                    while (totalRead < 8192) {
                        val r = input.read(temp)
                        if (r <= 0) break
                        buf.write(temp, 0, r)
                        totalRead += r
                    }
                    peekBytes = buf.toByteArray()
                }
            }
        }

        val resolvedName = resolveBestFileName(finalUrl, contentDisposition, contentType, peekBytes)
        val finalMime = resolveBestMime(resolvedName, contentType)
        ProbeResult(
            finalUrl = finalUrl,
            fileName = resolvedName,
            contentLength = contentLength.coerceAtLeast(0L),
            mimeType = finalMime
        )
    }

    fun startOrResumeDownload(
        id: String,
        url: String,
        fileName: String,
        referer: String?,
        offsetBytes: Long,
        savePath: String?,
        speedLimitKB: Int,
    ) {
        if (!hasStoragePermission()) {
            onError(id, "يرجى منح إذن الوصول إلى الملفات أولاً للتحميل في مجلد MDM")
            onPermissionRequired(id)
            return
        }

        pausedIds.remove(id)
        cancelledIds.remove(id)
        jobs[id]?.cancel()

        val notifId = notifIdFor(id)
        jobs[id] = scope.launch {
            acquireLocks()
            val startTimeMs = System.currentTimeMillis()
            var displaySafeName = sanitizeName(fileName.ifBlank { "download" })
            var lastPct = 0
            try {
                showNotification(id, notifId, displaySafeName, 0, "0% | جاري الاتصال...", true)
                onFloatProgress(0, "0% • $displaySafeName", "جاري الاتصال بالخادم...")

                val targetDir = resolveTargetDir(savePath)
                val probe = probeUrl(url, referer)
                val cleanName = chooseFinalFileName(fileName, probe.fileName)
                displaySafeName = cleanName
                val activeUrl = probe.finalUrl

                val useDirectPublicFile = canWriteDirectlyToPublicDir(targetDir)
                val workingFile = if (useDirectPublicFile) {
                    File(targetDir, cleanName)
                } else {
                    val tempDir = File(context.getExternalFilesDir("partial") ?: context.filesDir, "mdm_tmp").apply { mkdirs() }
                    File(tempDir, "${id}_$cleanName")
                }

                val resumeFrom = if (offsetBytes > 0L && workingFile.exists()) {
                    workingFile.length().coerceAtMost(offsetBytes)
                } else if (workingFile.exists() && offsetBytes == 0L) {
                    workingFile.delete()
                    0L
                } else {
                    0L
                }

                val cookie = runCatching { CookieManager.getInstance().getCookie(activeUrl) }.getOrNull().orEmpty()
                val reqBuilder = Request.Builder()
                    .url(activeUrl)
                    .get()
                    .applyCommonHeaders(cookie, referer)
                if (resumeFrom > 0L) {
                    reqBuilder.addHeader("Range", "bytes=$resumeFrom-")
                }

                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        throw IllegalStateException("خطأ من الخادم: ${resp.code}")
                    }

                    val body = resp.body
                    val isPartial = resp.code == 206
                    val actualStart = if (isPartial) resumeFrom else 0L
                    if (!isPartial && workingFile.exists()) {
                        workingFile.delete()
                    }

                    val bodyLen = body.contentLength()
                    val totalSize = when {
                        isPartial && bodyLen > 0L -> actualStart + bodyLen
                        bodyLen > 0L -> bodyLen
                        probe.contentLength > 0L -> probe.contentLength
                        else -> 0L
                    }

                    var finalFileName = cleanName
                    val respCd = resp.header("Content-Disposition").orEmpty()
                    val respMime = resp.header("Content-Type").orEmpty()

                    val input = BufferedInputStream(body.byteStream(), 16 * 1024)
                    val firstChunk = ByteArray(8192)
                    val firstRead = input.read(firstChunk)

                    if (firstRead > 0 && actualStart == 0L) {
                        val headerBytes = firstChunk.copyOf(firstRead)
                        val better = resolveBestFileName(
                            resp.request.url.toString(),
                            respCd,
                            respMime,
                            headerBytes
                        )
                        if (shouldPreferBetterName(finalFileName, better)) {
                            finalFileName = better
                            displaySafeName = better
                        }
                    }

                    val outputFile = if (useDirectPublicFile && finalFileName != workingFile.name) {
                        File(targetDir, finalFileName)
                    } else {
                        workingFile
                    }
                    outputFile.parentFile?.mkdirs()

                    var downloaded = actualStart
                    var lastReportTime = System.currentTimeMillis()
                    var lastReportBytes = downloaded
                    var lastNotifTime = 0L
                    var windowStart = System.currentTimeMillis()
                    var windowBytes = 0L

                    val raf = RandomAccessFile(outputFile, "rw")
                    raf.use { out ->
                        out.seek(actualStart)
                        if (firstRead > 0) {
                            out.write(firstChunk, 0, firstRead)
                            downloaded += firstRead
                            windowBytes += firstRead
                        }

                        val buffer = ByteArray(32 * 1024)
                        while (isActive && !pausedIds.contains(id) && !cancelledIds.contains(id)) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            windowBytes += read

                            if (speedLimitKB > 0) {
                                val maxBytesPerSec = speedLimitKB * 1024L
                                val elapsed = (System.currentTimeMillis() - windowStart).coerceAtLeast(1L)
                                val expectedMs = (windowBytes * 1000L) / maxBytesPerSec
                                if (expectedMs > elapsed) {
                                    delay((expectedMs - elapsed).coerceAtMost(250L))
                                }
                                if (elapsed >= 1000L) {
                                    windowStart = System.currentTimeMillis()
                                    windowBytes = 0L
                                }
                            }

                            val now = System.currentTimeMillis()
                            if (now - lastReportTime >= 250L) {
                                val dt = (now - lastReportTime).coerceAtLeast(1L)
                                val speed = ((downloaded - lastReportBytes) * 1000L) / dt
                                lastReportTime = now
                                lastReportBytes = downloaded
                                val effectiveTotal = totalSize.coerceAtLeast(downloaded)
                                val pct = if (effectiveTotal > 0L) ((downloaded * 100L) / effectiveTotal).toInt().coerceIn(0, 99) else 0
                                lastPct = pct
                                onProgress(id, downloaded, effectiveTotal, speed.coerceAtLeast(0L))

                                if (now - lastNotifTime >= 500L) {
                                    lastNotifTime = now
                                    val elapsedSec = ((now - startTimeMs) / 1000L).coerceAtLeast(1L)
                                    val remSec = if (speed > 0L && effectiveTotal > downloaded) (effectiveTotal - downloaded) / speed else 0L
                                    val sub = "$pct% | ${fmtSize(effectiveTotal)} | ${fmtSpeed(speed)} | ${fmtDur(elapsedSec)}"
                                    showNotification(id, notifId, displaySafeName, pct, sub, true)
                                    onFloatProgress(
                                        pct,
                                        "$pct% • $displaySafeName",
                                        "${fmtSize(downloaded)}/${fmtSize(effectiveTotal)} • ${fmtSpeed(speed)} • متبقي ${fmtDur(remSec)}"
                                    )
                                }
                            }
                        }
                    }

                    if (cancelledIds.contains(id)) {
                        outputFile.delete()
                        notifManager?.cancel(notifId)
                        return@launch
                    }
                    if (pausedIds.contains(id)) {
                        showNotification(id, notifId, displaySafeName, lastPct, "متوقف مؤقتاً ($lastPct%)", false)
                        onFloatProgress(lastPct, "$lastPct% • متوقف مؤقتاً • $displaySafeName", "تم التوقف مؤقتاً")
                        return@launch
                    }

                    var finalSavedPath = outputFile.absolutePath
                    if (!useDirectPublicFile) {
                        finalSavedPath = saveToMediaStoreDownloads(outputFile, finalFileName, resolveBestMime(finalFileName, respMime))
                            ?: outputFile.absolutePath
                        outputFile.delete()
                    } else {
                        MediaScannerConnection.scanFile(context, arrayOf(finalSavedPath), null, null)
                    }

                    val finalBytes = downloaded.coerceAtLeast(totalSize)
                    showNotification(id, notifId, displaySafeName, 100, "100% | ${fmtSize(finalBytes)} | اكتمل", false)
                    onFloatProgress(100, "100% • اكتمل • $displaySafeName", "الحجم النهائي: ${fmtSize(finalBytes)}")
                    onCompleted(id, finalBytes, finalSavedPath)
                }
            } catch (_: CancellationException) {
                if (pausedIds.contains(id)) {
                    showNotification(id, notifId, displaySafeName, lastPct, "متوقف مؤقتاً ($lastPct%)", false)
                    onFloatProgress(lastPct, "$lastPct% • متوقف مؤقتاً • $displaySafeName", "تم التوقف مؤقتاً")
                }
            } catch (e: Exception) {
                if (!pausedIds.contains(id) && !cancelledIds.contains(id)) {
                    showNotification(id, notifId, displaySafeName, 0, "تعذر التحميل", false)
                    onError(id, e.localizedMessage ?: "تعذر إكمال التحميل")
                }
            } finally {
                jobs.remove(id)
                releaseLocksIfIdle()
            }
        }
    }

    fun pauseDownload(id: String) {
        pausedIds.add(id)
        jobs[id]?.cancel()
    }

    fun cancelDownload(id: String) {
        cancelledIds.add(id)
        pausedIds.remove(id)
        jobs[id]?.cancel()
        notifManager?.cancel(notifIdFor(id))
    }

    fun cancelAllActive() {
        jobs.keys.toList().forEach { cancelDownload(it) }
    }

    fun saveTextFile(id: String, fileName: String, content: String, savePath: String?) {
        if (!hasStoragePermission()) {
            onError(id, "يرجى منح إذن الوصول إلى الملفات أولاً")
            onPermissionRequired(id)
            return
        }
        scope.launch {
            try {
                val targetDir = resolveTargetDir(savePath)
                val cleanName = sanitizeName(fileName.ifBlank { "page_${System.currentTimeMillis()}.html" })
                val data = content.toByteArray(Charsets.UTF_8)
                val savedPath = if (canWriteDirectlyToPublicDir(targetDir)) {
                    val out = File(targetDir, cleanName)
                    FileOutputStream(out).use { it.write(data) }
                    MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), null, null)
                    out.absolutePath
                } else {
                    val tmp = File(context.cacheDir, cleanName)
                    FileOutputStream(tmp).use { it.write(data) }
                    val uriPath = saveToMediaStoreDownloads(tmp, cleanName, "text/html") ?: tmp.absolutePath
                    tmp.delete()
                    uriPath
                }
                onCompleted(id, data.size.toLong(), savedPath)
            } catch (e: Exception) {
                onError(id, e.localizedMessage ?: "فشل حفظ الملف")
            }
        }
    }

    fun saveSiteZip(id: String, pageUrl: String, zipName: String, assetUrls: List<String>, savePath: String?) {
        if (!hasStoragePermission()) {
            onError(id, "يرجى منح إذن الوصول إلى الملفات أولاً")
            onPermissionRequired(id)
            return
        }
        scope.launch {
            try {
                val targetDir = resolveTargetDir(savePath)
                val cleanZip = sanitizeName(zipName.ifBlank { "site_bundle.zip" })
                val tmpZip = File(context.cacheDir, cleanZip)
                val allUrls = (listOf(pageUrl) + assetUrls).distinct().take(60)
                val totalCount = allUrls.size.coerceAtLeast(1)

                ZipOutputStream(FileOutputStream(tmpZip)).use { zos ->
                    allUrls.forEachIndexed { idx, u ->
                        if (pausedIds.contains(id) || cancelledIds.contains(id)) return@use
                        runCatching {
                            val req = Request.Builder().url(u).get().applyCommonHeaders("", pageUrl).build()
                            client.newCall(req).execute().use { r ->
                                if (r.isSuccessful) {
                                    val bytes = r.body.bytes()
                                    val entryName = if (idx == 0) "index.html" else "assets/${idx}_${sanitizeName(extractNameFromUrl(u))}"
                                    zos.putNextEntry(ZipEntry(entryName))
                                    zos.write(bytes)
                                    zos.closeEntry()
                                }
                            }
                        }
                        onProgress(id, (idx + 1).toLong() * 50000L, totalCount.toLong() * 50000L, 120000L)
                    }
                }

                if (cancelledIds.contains(id) || pausedIds.contains(id)) {
                    tmpZip.delete()
                    return@launch
                }

                val size = tmpZip.length()
                val savedPath = if (canWriteDirectlyToPublicDir(targetDir)) {
                    val out = File(targetDir, cleanZip)
                    tmpZip.copyTo(out, overwrite = true)
                    tmpZip.delete()
                    MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), null, null)
                    out.absolutePath
                } else {
                    val uriPath = saveToMediaStoreDownloads(tmpZip, cleanZip, "application/zip") ?: tmpZip.absolutePath
                    tmpZip.delete()
                    uriPath
                }
                onCompleted(id, size, savedPath)
            } catch (e: Exception) {
                onError(id, e.localizedMessage ?: "فشل ضغط الموقع")
            }
        }
    }

    suspend fun fetchText(url: String, referer: String?): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
            val req = Request.Builder().url(url).get().applyCommonHeaders(cookie, referer).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body.string()
            }
        }
    }

    private fun showNotification(taskId: String, notifId: Int, title: String, pct: Int, subText: String, ongoing: Boolean) {
        val nm = notifManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val contentPi = launch?.let { PendingIntent.getActivity(context, notifId, it, piFlags) }

            val nb = NotificationCompat.Builder(context, NOTIF_CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(subText)
                .setSmallIcon(R.drawable.my_logo)
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setColor(Color.parseColor("#E8A87C"))
                .setContentIntent(contentPi)

            if (ongoing) {
                nb.setProgress(100, pct.coerceIn(0, 100), pct <= 0)
                val pauseIntent = Intent(ACTION_NOTIF_BTN).apply {
                    setPackage(context.packageName)
                    putExtra("action", "pause")
                    putExtra("taskId", taskId)
                    putExtra("notifId", notifId)
                }
                val stopIntent = Intent(ACTION_NOTIF_BTN).apply {
                    setPackage(context.packageName)
                    putExtra("action", "stop")
                    putExtra("taskId", taskId)
                    putExtra("notifId", notifId)
                }
                nb.addAction(
                    android.R.drawable.ic_media_pause,
                    "إيقاف مؤقت",
                    PendingIntent.getBroadcast(context, notifId * 2 + 1, pauseIntent, piFlags)
                )
                nb.addAction(
                    android.R.drawable.ic_delete,
                    "توقف",
                    PendingIntent.getBroadcast(context, notifId * 2 + 2, stopIntent, piFlags)
                )
            } else {
                nb.setProgress(0, 0, false)
            }
            nm.notify(notifId, nb.build())
        }
    }

    private fun notifIdFor(taskId: String): Int = 1000 + (abs(taskId.hashCode()) % 50000)

    private fun fmtSize(bytes: Long): String {
        if (bytes <= 0L) return "0MB"
        if (bytes >= 1073741824L) return String.format(Locale.US, "%.2fGB", bytes / 1073741824.0)
        if (bytes >= 1048576L) return String.format(Locale.US, "%.1fMB", bytes / 1048576.0)
        return String.format(Locale.US, "%.1fKB", bytes / 1024.0)
    }

    private fun fmtSpeed(bps: Long): String {
        if (bps <= 0L) return "0KB/s"
        if (bps >= 1048576L) return String.format(Locale.US, "%.2fMB/s", bps / 1048576.0)
        return String.format(Locale.US, "%.2fKB/s", bps / 1024.0)
    }

    private fun fmtDur(secInput: Long): String {
        val sec = secInput.coerceAtLeast(0L)
        if (sec >= 3600L) return "${sec / 3600}h"
        if (sec >= 60L) return "${sec / 60}m${sec % 60}s"
        return "${sec}s"
    }

    private fun resolveTargetDir(savePath: String?): File {
        val defaultMdm = getMdmDownloadDir()
        if (savePath.isNullOrBlank()) return defaultMdm
        return runCatching {
            val f = File(savePath)
            if (f.absolutePath.contains("MDM", ignoreCase = true)) f else defaultMdm
        }.getOrDefault(defaultMdm)
    }

    private fun canWriteDirectlyToPublicDir(dir: File): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                return false
            }
            if (!dir.exists()) dir.mkdirs()
            val probe = File(dir, ".mdm_write_test_${System.nanoTime()}")
            probe.createNewFile().also { created -> if (created) probe.delete() }
        }.getOrDefault(false)
    }

    private fun saveToMediaStoreDownloads(sourceFile: File, fileName: String, mimeType: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MDM")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri: Uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "/storage/emulated/0/Download/MDM/$fileName"
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }
fun savePngScreenshot(bitmap: android.graphics.Bitmap, fileName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "image/png")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MDM")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                val out = File(getMdmDownloadDir(), fileName)
                FileOutputStream(out).use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), null, null)
                true
            }
        }.getOrDefault(false)
    }
    private fun Request.Builder.applyCommonHeaders(cookie: String, referer: String?): Request.Builder {
        addHeader("User-Agent", DEFAULT_USER_AGENT)
        if (cookie.isNotBlank()) addHeader("Cookie", cookie)
        if (!referer.isNullOrBlank()) addHeader("Referer", referer)
        return this
    }

    fun resolveBestFileName(url: String, contentDisposition: String?, mimeType: String?, magicBytes: ByteArray): String {
        val cdName = parseContentDisposition(contentDisposition)
        val urlName = extractNameFromUrl(url)
        val magicExt = detectExtFromMagicBytes(magicBytes, url, cdName)
        val mimeExt = if (!isGenericBinaryMime(mimeType)) extensionFromMime(mimeType) else ""

        var base = when {
            cdName.isNotBlank() -> cdName
            urlName.isNotBlank() -> urlName
            else -> "download_${System.currentTimeMillis()}"
        }

        val currentExt = base.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val badExt = currentExt.isEmpty() || currentExt in setOf("bin", "php", "asp", "aspx", "jsp", "do", "cgi", "dl", "download")

        if (badExt) {
            val chosenExt = when {
                magicExt.isNotBlank() -> magicExt
                mimeExt.isNotBlank() && mimeExt != "bin" -> mimeExt
                else -> ""
            }
            if (chosenExt.isNotBlank()) {
                val stem = if (currentExt.isNotEmpty() && currentExt.length <= 8) {
                    base.substringBeforeLast('.')
                } else base
                base = "$stem.$chosenExt"
            }
        } else if (currentExt == "zip" && magicExt == "apk") {
            base = "${base.substringBeforeLast('.')}.apk"
        }

        return sanitizeName(base)
    }

    private fun chooseFinalFileName(requested: String, probed: String): String {
        val reqClean = sanitizeName(requested)
        val reqExt = reqClean.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val probedExt = probed.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (reqClean.isBlank()) return probed
        if ((reqExt.isEmpty() || reqExt == "bin") && probedExt.isNotEmpty() && probedExt != "bin") {
            return if (reqExt == "bin") "${reqClean.substringBeforeLast('.')}.$probedExt" else probed
        }
        return reqClean
    }

    private fun shouldPreferBetterName(current: String, better: String): Boolean {
        val curExt = current.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val betExt = better.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return (curExt.isEmpty() || curExt == "bin") && betExt.isNotEmpty() && betExt != "bin"
    }

    private fun detectExtFromMagicBytes(bytes: ByteArray, url: String, cdName: String): String {
        if (bytes.size < 4) return ""
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF

        if (b0 == 0x50 && b1 == 0x4B && (b2 == 0x03 || b2 == 0x05) && (b3 == 0x04 || b3 == 0x06)) {
            val ascii = String(bytes, Charsets.ISO_8859_1)
            val lowUrl = url.lowercase(Locale.ROOT)
            val lowCd = cdName.lowercase(Locale.ROOT)
            if (ascii.contains("AndroidManifest.xml") ||
                ascii.contains("classes.dex") ||
                lowUrl.contains("uptodown") ||
                lowUrl.contains("apkpure") ||
                lowUrl.contains("apkmirror") ||
                lowUrl.contains(".apk") ||
                lowCd.contains(".apk")
            ) {
                return "apk"
            }
            if (ascii.contains("word/")) return "docx"
            if (ascii.contains("xl/")) return "xlsx"
            if (ascii.contains("ppt/")) return "pptx"
            return "zip"
        }
        if (b0 == 0x25 && b1 == 0x50 && b2 == 0x44 && b3 == 0x46) return "pdf"
        if (b0 == 0x52 && b1 == 0x61 && b2 == 0x72 && b3 == 0x21) return "rar"
        if (b0 == 0x37 && b1 == 0x7A && b2 == 0xBC && b3 == 0xAF) return "7z"
        if (b0 == 0x1F && b1 == 0x8B && b2 == 0x08) return "gz"
        if (b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3) return "mkv"
        if (bytes.size >= 8 && bytes[4].toInt() == 0x66 && bytes[5].toInt() == 0x74 && bytes[6].toInt() == 0x79 && bytes[7].toInt() == 0x70) return "mp4"
        if ((b0 == 0x49 && b1 == 0x44 && b2 == 0x33) || (b0 == 0xFF && (b1 and 0xE0) == 0xE0)) return "mp3"
        if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return "jpg"
        if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return "png"
        if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) return "gif"
        if (b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 && bytes.size >= 12) {
            val tag = String(bytes, 8, 4, Charsets.US_ASCII)
            if (tag == "WEBP") return "webp"
            if (tag == "AVI ") return "avi"
            if (tag == "WAVE") return "wav"
        }
        if (b0 == 0x4D && b1 == 0x5A) return "exe"
        return ""
    }

    private fun parseContentDisposition(cd: String?): String {
        if (cd.isNullOrBlank()) return ""
        val utf8Match = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')?([^;\r\n]+)""", RegexOption.IGNORE_CASE).find(cd)
        if (utf8Match != null) {
            val raw = utf8Match.groupValues[1].trim().trim('"', '\'')
            val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            if (decoded.isNotBlank()) return sanitizeName(decoded)
        }
        val simpleMatch = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE).find(cd)
        if (simpleMatch != null) {
            val raw = simpleMatch.groupValues[1].trim()
            val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            if (decoded.isNotBlank()) return sanitizeName(decoded)
        }
        return ""
    }

    private fun extractNameFromUrl(url: String): String {
        return runCatching {
            val uri = Uri.parse(url)
            for (k in listOf("filename", "file", "fn", "name", "download", "title", "attname")) {
                val p = uri.getQueryParameter(k)
                if (!p.isNullOrBlank()) return sanitizeName(p.substringAfterLast('/'))
            }
            val segments = uri.pathSegments
            for (i in segments.indices.reversed()) {
                val seg = sanitizeName(URLDecoder.decode(segments[i], "UTF-8"))
                if (seg.isNotBlank() && seg.lowercase(Locale.ROOT) !in setOf("download", "file", "get", "dwn", "dl")) {
                    return seg
                }
            }
            ""
        }.getOrDefault("")
    }

    private fun isGenericBinaryMime(mime: String?): Boolean {
        val low = mime?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim().orEmpty()
        return low.isBlank() ||
            low == "application/octet-stream" ||
            low == "binary/octet-stream" ||
            low == "application/binary" ||
            low == "application/unknown" ||
            low == "application/force-download"
    }

    private fun extensionFromMime(mime: String?): String {
        val clean = mime?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim().orEmpty()
        return when (clean) {
            "application/vnd.android.package-archive", "application/x-apk" -> "apk"
            "application/xapk" -> "xapk"
            "application/zip", "application/x-zip-compressed" -> "zip"
            "application/x-rar-compressed", "application/vnd.rar" -> "rar"
            "application/x-7z-compressed" -> "7z"
            "application/pdf" -> "pdf"
            "application/x-bittorrent" -> "torrent"
            "application/vnd.apple.mpegurl", "application/x-mpegurl" -> "m3u8"
            else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(clean).orEmpty()
        }
    }

    private fun resolveBestMime(fileName: String, serverMime: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext == "apk") return "application/vnd.android.package-archive"
        if (ext.isNotBlank()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return serverMime.substringBefore(';').trim().ifBlank { "application/octet-stream" }
    }

    private fun sanitizeName(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_").trim()

    fun shutdown() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock.release() }
    }

    companion object {
        const val ACTION_NOTIF_BTN = "com.idm.mobile.NOTIF_ACTION"
        private const val NOTIF_CHANNEL_ID = "idm_downloads_channel"
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}





