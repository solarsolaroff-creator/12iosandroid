package com.ios12.ipsw

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import android.system.Os
import android.system.OsConstants
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.SocketTimeoutException
import java.net.UnknownHostException

sealed interface DownloadPhase {
    data object Idle : DownloadPhase
    data object Resolving : DownloadPhase
    data class Available(val info: IpswInfo, val existingBytes: Long) : DownloadPhase
    data class Downloading(
        val info: IpswInfo,
        val downloaded: Long,
        val total: Long,
        val speedBps: Long,
        val paused: Boolean
    ) : DownloadPhase
    data class Verifying(val info: IpswInfo, val progress: Float) : DownloadPhase
    data class Verified(val info: IpswInfo, val location: String, val bytes: Long) : DownloadPhase
    data class Error(val message: String, val info: IpswInfo? = null) : DownloadPhase
}

private enum class TransferOutcome { Completed, Paused, Cancelled }

/**
 * Качает оригинальный IPSW Apple в общую папку «Загрузки» (MediaStore на Android 10+,
 * файл в Downloads на старых версиях), умеет ставиться на паузу, продолжать с места
 * остановки и проверяет SHA-1 + SHA-256 перед тем, как отметить файл готовым.
 */
class IpswDownloadManager(private val context: Context) {

    var phase: DownloadPhase by mutableStateOf(DownloadPhase.Idle)
        private set

    var lastInfo: IpswInfo? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    private var job: Job? = null

    @Volatile
    private var pauseRequested = false

    @Volatile
    private var cancelRequested = false
    private var resumeRequested = false

    private fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    private fun launchWorker(block: suspend (Job) -> Unit): Job {
        lateinit var launched: Job
        launched = scope.launch(start = CoroutineStart.LAZY) { block(launched) }
        job = launched
        launched.start()
        return launched
    }

    // ---------------------------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------------------------

    fun start() {
        if (phase is DownloadPhase.Idle) resolve()
    }

    fun resolve() {
        if (job?.isActive == true) return
        phase = DownloadPhase.Resolving
        launchWorker { self ->
            try {
                val info = withContext(Dispatchers.IO) { IpswRepository.resolve() }
                lastInfo = info
                if (job !== self) return@launchWorker
                val existing = withContext(Dispatchers.IO) { targetSize() }
                if (job !== self) return@launchWorker
                when {
                    existing <= 0L -> phase = DownloadPhase.Available(info, 0L)
                    info.size > 0 && existing == info.size -> verifyTarget(info, self)
                    info.size > 0 && existing > info.size -> {
                        withContext(Dispatchers.IO) { cleanupTarget() }
                        if (job === self) phase = DownloadPhase.Available(info, 0L)
                    }
                    else -> phase = DownloadPhase.Available(info, existing)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (job === self) phase = DownloadPhase.Error(humanError(t), lastInfo)
            }
        }
    }

    fun download(info: IpswInfo) {
        val previous = job
        val previousActive = previous?.isActive == true
        if (!previousActive) {
            cancelRequested = false
            pauseRequested = false
            resumeRequested = false
        }
        val existing = targetSize()
        phase = DownloadPhase.Downloading(info, existing, info.size, 0L, paused = pauseRequested)
        launchWorker { self ->
            try {
                previous?.join()
                if (job !== self) return@launchWorker
                cancelRequested = false
                resumeRequested = false
                runTransferLoop(info, self)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                if (job === self) phase = DownloadPhase.Error(humanError(t), info)
            }
        }
    }

    fun pause() {
        val current = phase as? DownloadPhase.Downloading ?: return
        if (current.paused) return
        pauseRequested = true
        resumeRequested = false
        phase = current.copy(paused = true, speedBps = 0L)
    }

    fun resume() {
        val current = phase as? DownloadPhase.Downloading ?: return
        if (!current.paused) return
        pauseRequested = false
        resumeRequested = true
        if (job?.isActive == true) {
            phase = current.copy(paused = false, speedBps = 0L)
        } else {
            resumeRequested = false
            download(current.info)
        }
    }

    fun cancelDownload() {
        val current = phase as? DownloadPhase.Downloading ?: return
        cancelRequested = true
        pauseRequested = false
        resumeRequested = false
        phase = DownloadPhase.Available(current.info, targetSize())
    }

    fun retry() {
        val info = lastInfo
        if (info != null) download(info) else resolve()
    }

    fun deleteFile() {
        val info = lastInfo
        cancelRequested = true
        pauseRequested = false
        resumeRequested = false
        cleanupTarget()
        phase = if (info != null) DownloadPhase.Available(info, 0L) else DownloadPhase.Idle
    }

    /** Uri готового файла в MediaStore (только Android 10+). */
    fun targetUri(): Uri? {
        if (!isModern()) return null
        val s = prefs.getString(KEY_DONE_URI, null) ?: prefs.getString(KEY_PENDING_URI, null)
        return s?.let(Uri::parse)
    }

    fun legacyFilePath(): String = legacyFile().absolutePath

    // ---------------------------------------------------------------------------------------
    // Transfer loop
    // ---------------------------------------------------------------------------------------

    private suspend fun runTransferLoop(info: IpswInfo, self: Job) {
        var stalls = 0
        var lastBytes = withContext(Dispatchers.IO) { targetSize() }
        while (true) {
            if (job !== self) return
            val outcome = withContext(Dispatchers.IO) { runTransfer(info, self) }
            if (job !== self) return
            when (outcome) {
                TransferOutcome.Completed -> {
                    resumeRequested = false
                    verifyTarget(info, self)
                    return
                }
                TransferOutcome.Cancelled -> {
                    resumeRequested = false
                    withContext(Dispatchers.IO) { cleanupTarget() }
                    if (job === self) phase = DownloadPhase.Available(info, 0L)
                    return
                }
                TransferOutcome.Paused -> {
                    if (cancelRequested) {
                        resumeRequested = false
                        withContext(Dispatchers.IO) { cleanupTarget() }
                        if (job === self) phase = DownloadPhase.Available(info, 0L)
                        return
                    }
                    if (resumeRequested) {
                        resumeRequested = false
                        val bytes = withContext(Dispatchers.IO) { targetSize() }
                        if (job === self) phase = DownloadPhase.Downloading(info, bytes, info.size, 0L, paused = false)
                        stalls = 0
                        lastBytes = bytes
                        continue
                    }
                    if (!pauseRequested) {
                        // Соединение оборвалось само по себе — пробуем докачать с этого же места.
                        val bytes = withContext(Dispatchers.IO) { targetSize() }
                        stalls = if (bytes > lastBytes) 0 else stalls + 1
                        lastBytes = bytes
                        if (stalls < 6) {
                            if (job === self) phase = DownloadPhase.Downloading(info, bytes, info.size, 0L, paused = false)
                            delay(500)
                            continue
                        }
                        if (job === self) {
                            phase = DownloadPhase.Error(
                                "Соединение с сервером Apple постоянно обрывается. Уже скачано " +
                                    "${IpswRepository.formatBytes(bytes)} из ${IpswRepository.formatBytes(info.size)} — " +
                                    "нажмите «Повторить», чтобы продолжить с этого места.",
                                info
                            )
                        }
                        return
                    }
                    val bytes = withContext(Dispatchers.IO) { targetSize() }
                    if (job === self) phase = DownloadPhase.Downloading(info, bytes, info.size, 0L, paused = true)
                    return
                }
            }
        }
    }

    private fun runTransfer(info: IpswInfo, self: Job): TransferOutcome {
        if (cancelRequested) return TransferOutcome.Cancelled
        if (pauseRequested) return TransferOutcome.Paused
        return if (isModern()) runTransferModern(info, self) else runTransferLegacy(info, self)
    }

    private fun runTransferModern(info: IpswInfo, self: Job): TransferOutcome {
        val uri = ensurePendingItem()
        val pfd = resolver.openFileDescriptor(uri, "rw")
            ?: throw IOException("Не удалось открыть файл в папке «Загрузки»")
        var out: OutputStream? = null
        try {
            var existing = pfd.statSize.coerceAtLeast(0L)
            if (info.size > 0 && existing > info.size) {
                truncate(pfd)
                existing = 0L
            }
            if (info.size > 0 && existing == info.size) return TransferOutcome.Completed
            ensureSpace((info.size - existing).coerceAtLeast(0L), dataFreeBytes())
            if (cancelRequested) return TransferOutcome.Cancelled
            if (pauseRequested) return TransferOutcome.Paused

            val conn = IpswRepository.openFollowing(info.url, existing)
            try {
                val code = conn.responseCode
                if (code == 416 && existing > 0L) {
                    if (info.size > 0 && existing >= info.size) return TransferOutcome.Completed
                    truncate(pfd)
                    pfd.close()
                    return runTransferModern(info, self)
                }
                if (code != 200 && code != 206) throw IOException(httpMessage(code))
                val append = code == 206 && existing > 0L
                if (append) {
                    Os.lseek(pfd.fileDescriptor, existing, OsConstants.SEEK_SET)
                } else {
                    existing = 0L
                    truncate(pfd)
                }
                out = ParcelFileDescriptor.AutoCloseOutputStream(pfd)
                return pump(info, conn, out, existing, self)
            } finally {
                conn.disconnect()
            }
        } finally {
            val stream = out
            if (stream != null) runCatching { stream.close() } else runCatching { pfd.close() }
        }
    }

    private fun runTransferLegacy(info: IpswInfo, self: Job): TransferOutcome {
        val target = legacyFile()
        var existing = if (target.exists()) target.length() else 0L
        if (info.size > 0 && existing > info.size) {
            RandomAccessFile(target, "rw").use { it.setLength(0) }
            existing = 0L
        }
        if (info.size > 0 && existing == info.size) return TransferOutcome.Completed
        val usable = runCatching { target.parentFile?.usableSpace ?: Long.MAX_VALUE }.getOrDefault(Long.MAX_VALUE)
        ensureSpace((info.size - existing).coerceAtLeast(0L), usable)
        if (cancelRequested) return TransferOutcome.Cancelled
        if (pauseRequested) return TransferOutcome.Paused

        val conn = IpswRepository.openFollowing(info.url, existing)
        try {
            val code = conn.responseCode
            if (code == 416 && existing > 0L) {
                if (info.size > 0 && existing >= info.size) return TransferOutcome.Completed
                RandomAccessFile(target, "rw").use { it.setLength(0) }
                return runTransferLegacy(info, self)
            }
            if (code != 200 && code != 206) throw IOException(httpMessage(code))
            val append = code == 206 && existing > 0L
            if (!append) existing = 0L
            FileOutputStream(target, append).use { out ->
                return pump(info, conn, out, existing, self)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun pump(
        info: IpswInfo,
        conn: java.net.HttpURLConnection,
        out: OutputStream,
        startOffset: Long,
        self: Job
    ): TransferOutcome {
        val contentLength = conn.contentLengthLong
        val total = if (info.size > 0) info.size else if (contentLength > 0) startOffset + contentLength else 0L
        var downloaded = startOffset
        val input = conn.inputStream
        val buffer = ByteArray(256 * 1024)
        var lastPostNs = 0L
        var windowStartNs = System.nanoTime()
        var windowBytes = downloaded
        var speed = 0L
        while (true) {
            if (cancelRequested) {
                runCatching { out.flush() }
                return TransferOutcome.Cancelled
            }
            if (pauseRequested) {
                runCatching { out.flush() }
                return TransferOutcome.Paused
            }
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            downloaded += n
            val now = System.nanoTime()
            if (now - windowStartNs >= 500_000_000L) {
                val dt = (now - windowStartNs).coerceAtLeast(1L)
                speed = ((downloaded - windowBytes).toDouble() * 1_000_000_000.0 / dt).toLong().coerceAtLeast(0L)
                windowStartNs = now
                windowBytes = downloaded
            }
            if (now - lastPostNs >= 250_000_000L) {
                lastPostNs = now
                val d = downloaded
                val t = total
                val s = speed
                post { updateProgress(self, d, t, s) }
            }
        }
        out.flush()
        val d = downloaded
        post { updateProgress(self, d, total, speed) }
        return if (total > 0L && downloaded >= total) TransferOutcome.Completed else TransferOutcome.Paused
    }

    private fun updateProgress(self: Job, downloaded: Long, total: Long, speed: Long) {
        if (job !== self) return
        val current = phase as? DownloadPhase.Downloading ?: return
        phase = current.copy(
            downloaded = downloaded,
            total = if (total > 0L) total else current.total,
            speedBps = if (current.paused) 0L else speed
        )
    }

    // ---------------------------------------------------------------------------------------
    // Verification
    // ---------------------------------------------------------------------------------------

    private suspend fun verifyTarget(info: IpswInfo, self: Job) {
        phase = DownloadPhase.Verifying(info, 0f)
        try {
            val result = withContext(Dispatchers.IO) {
                openTargetInput().use { input ->
                    IpswRepository.verify(input, info.size) { p ->
                        post {
                            if (job === self) {
                                val current = phase
                                if (current is DownloadPhase.Verifying) phase = current.copy(progress = p)
                            }
                        }
                    }
                }
            }
            if (job !== self) return
            val sha1Ok = result.sha1.equals(info.sha1, ignoreCase = true)
            val sha256Ok = info.sha256.isBlank() || result.sha256.equals(info.sha256, ignoreCase = true)
            val sizeOk = info.size <= 0L || result.size == info.size
            if (sha1Ok && sha256Ok && sizeOk) {
                val location = finalizePending()
                phase = DownloadPhase.Verified(info, location, result.size)
            } else {
                cleanupTarget()
                phase = DownloadPhase.Error(
                    "Контрольная сумма не совпала — файл повреждён и удалён. Скачайте IPSW заново.",
                    info
                )
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            if (job === self) phase = DownloadPhase.Error(humanError(t), info)
        }
    }

    // ---------------------------------------------------------------------------------------
    // MediaStore / files
    // ---------------------------------------------------------------------------------------

    private fun isModern(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    private fun dataFreeBytes(): Long =
        runCatching { StatFs(Environment.getDataDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)

    private fun ensureSpace(remaining: Long, freeBytes: Long) {
        if (remaining <= 0L) return
        val reserve = 128L * 1024 * 1024
        if (freeBytes in 1 until (remaining + reserve)) {
            throw IOException(
                "Недостаточно места: нужно ${IpswRepository.formatBytes(remaining)} и ещё 128 МБ запаса, " +
                    "а свободно ${IpswRepository.formatBytes(freeBytes)}."
            )
        }
    }

    private fun truncate(pfd: ParcelFileDescriptor) {
        val fd = pfd.fileDescriptor
        Os.lseek(fd, 0L, OsConstants.SEEK_SET)
        Os.ftruncate(fd, 0L)
    }

    private fun ensurePendingItem(): Uri {
        val pending = prefs.getString(KEY_PENDING_URI, null)
        val done = prefs.getString(KEY_DONE_URI, null)
        val existing = (pending ?: done)?.let(Uri::parse)
        if (existing != null) {
            val alive = runCatching {
                resolver.openFileDescriptor(existing, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (alive) {
                runCatching {
                    resolver.update(
                        existing,
                        ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 1) },
                        null,
                        null
                    )
                }
                prefs.edit().putString(KEY_PENDING_URI, existing.toString()).remove(KEY_DONE_URI).apply()
                return existing
            }
            runCatching { resolver.delete(existing, null, null) }
            prefs.edit().remove(KEY_PENDING_URI).remove(KEY_DONE_URI).apply()
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, IpswRepository.FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Не удалось создать файл в папке «Загрузки»")
        prefs.edit().putString(KEY_PENDING_URI, uri.toString()).remove(KEY_DONE_URI).apply()
        return uri
    }

    private fun finalizePending(): String {
        if (isModern()) {
            val pending = prefs.getString(KEY_PENDING_URI, null)
            if (pending != null) {
                val uri = Uri.parse(pending)
                runCatching {
                    resolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                        null,
                        null
                    )
                }
                prefs.edit().remove(KEY_PENDING_URI).putString(KEY_DONE_URI, pending).apply()
            }
            return "Загрузки/${IpswRepository.FILE_NAME}"
        }
        return legacyFile().absolutePath
    }

    private fun cleanupTarget() {
        if (isModern()) {
            val pending = prefs.getString(KEY_PENDING_URI, null)
            val done = prefs.getString(KEY_DONE_URI, null)
            for (s in listOfNotNull(pending, done).distinct()) {
                runCatching { resolver.delete(Uri.parse(s), null, null) }
            }
            prefs.edit().remove(KEY_PENDING_URI).remove(KEY_DONE_URI).apply()
        } else {
            runCatching { legacyFile().delete() }
        }
    }

    private fun targetSize(): Long {
        if (isModern()) {
            val s = prefs.getString(KEY_PENDING_URI, null) ?: prefs.getString(KEY_DONE_URI, null) ?: return 0L
            return querySize(Uri.parse(s))
        }
        val f = legacyFile()
        return if (f.exists()) f.length() else 0L
    }

    private fun querySize(uri: Uri): Long = runCatching {
        resolver.openFileDescriptor(uri, "r")?.use { it.statSize }?.takeIf { it >= 0L } ?: 0L
    }.getOrDefault(0L)

    private fun openTargetInput(): java.io.InputStream {
        if (isModern()) {
            val s = prefs.getString(KEY_PENDING_URI, null) ?: prefs.getString(KEY_DONE_URI, null)
                ?: throw IOException("Файл не найден: загрузка ещё не начиналась")
            return resolver.openInputStream(Uri.parse(s))
                ?: throw IOException("Не удалось открыть файл для проверки")
        }
        val f = legacyFile()
        if (!f.exists()) throw IOException("Файл не найден")
        return f.inputStream()
    }

    private fun legacyFile(): File {
        val base = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        ) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        } else {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "Download")
        }
        if (!base.exists()) base.mkdirs()
        return File(base, IpswRepository.FILE_NAME)
    }

    private fun httpMessage(code: Int): String = when (code) {
        403 -> "Сервер Apple запретил доступ (HTTP 403). Возможно, прошивка снята с подписи."
        404 -> "Файл не найден на сервере Apple (HTTP 404)."
        else -> "Сервер Apple вернул HTTP $code."
    }

    private fun humanError(t: Throwable): String = when (t) {
        is UnknownHostException -> "Нет связи с сервером Apple. Проверьте интернет и попробуйте снова."
        is SocketTimeoutException -> "Сервер Apple не отвечает. Попробуйте ещё раз."
        else -> t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
    }

    companion object {
        private const val PREFS = "ipsw_downloader"
        private const val KEY_PENDING_URI = "pending_uri"
        private const val KEY_DONE_URI = "done_uri"
    }
}
