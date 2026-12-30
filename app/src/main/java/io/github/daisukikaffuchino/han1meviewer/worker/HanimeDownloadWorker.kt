package io.github.daisukikaffuchino.han1meviewer.worker

import android.annotation.SuppressLint
import android.app.Notification
import android.content.ContentResolver
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.github.daisukikaffuchino.utils.LogUtil
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExperimentalWorkRequestBuilderApi
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.daisukikaffuchino.han1meviewer.DOWNLOAD_NOTIFICATION_CHANNEL
import io.github.daisukikaffuchino.han1meviewer.EMPTY_STRING
import io.github.daisukikaffuchino.han1meviewer.HanimeApplication
import io.github.daisukikaffuchino.han1meviewer.HFileManager
import io.github.daisukikaffuchino.han1meviewer.HFileManager.createVideoName
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.DatabaseRepo
import io.github.daisukikaffuchino.han1meviewer.logic.entity.download.DownloadGroupEntity
import io.github.daisukikaffuchino.han1meviewer.logic.entity.download.HanimeDownloadEntity
import io.github.daisukikaffuchino.han1meviewer.logic.network.ServiceCreator
import io.github.daisukikaffuchino.han1meviewer.logic.state.DownloadState
import io.github.daisukikaffuchino.han1meviewer.util.HImageLoader
import io.github.daisukikaffuchino.han1meviewer.util.SafFileManager
import io.github.daisukikaffuchino.han1meviewer.util.await
import coil3.asDrawable
import io.github.daisukikaffuchino.utils.createFileIfNotExists
import io.github.daisukikaffuchino.utils.saveTo
import io.github.daisukikaffuchino.utils.SonnerToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.internal.closeQuietly
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.SocketException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * 一次下载实际读写的目标。
 *
 * [uriString] 是数据库里保存的、也是实际创建出来的文档 URI：[safUri] 非空表示 SAF，
 * 否则 [file] 为普通文件。续传必须使用这里已有的 URI，不能按标题重新拼名字。
 */
private data class DownloadTarget(
    val uriString: String,
    val safUri: Uri?,
    val file: File?,
)

private fun downloadTargetFromStoredUri(raw: String): DownloadTarget {
    val uri = raw.toUri()
    return if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
        DownloadTarget(raw, uri, null)
    } else {
        DownloadTarget(raw, null, File(uri.path ?: raw))
    }
}

/**
 * @project Han1meViewer
 * @author Yenaly Liew
 * @time 2022/08/06 006 11:42
 */
class HanimeDownloadWorker(
    private val context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams), WorkerMixin {

    data class Args(
        val quality: String?,
        val downloadUrl: String?,
        val videoType: String?,
        val hanimeName: String,
        val videoCode: String,
        val coverUrl: String,
        val groupId: Int = DownloadGroupEntity.DEFAULT_GROUP_ID,
    ) {
        companion object {
            fun fromEntity(entity: HanimeDownloadEntity): Args {
                return Args(
                    quality = entity.quality,
                    downloadUrl = entity.videoUrl,
                    videoType = entity.suffix,
                    hanimeName = entity.title,
                    videoCode = entity.videoCode,
                    coverUrl = entity.coverUrl,
                    groupId = entity.groupId,
                )
            }
        }
    }

    companion object {
        const val TAG = "HanimeDownloadWorker"
        const val TAG_WAITING_PLACEHOLDER = "HanimeDownloadWorker_waiting_placeholder"

        const val RESPONSE_INTERVAL = 500L

        const val BACKOFF_DELAY = 10_000L

        private const val MAX_STREAM_RETRY_COUNT = 3
        private const val MAX_WORK_RETRY_COUNT = 3

        const val FAST_PATH_CANCEL = "fast_path_cancel"
        const val DELETE = "delete"
        const val QUALITY = "quality"
        const val DOWNLOAD_URL = "download_url"
        const val VIDEO_TYPE = "video_type"
        const val HANIME_NAME = "hanime_name"
        const val VIDEO_CODE = "video_code"
        const val COVER_URL = "cover_url"
        const val GROUP_ID = "group_id"
        const val REDOWNLOAD = "redownload"
        const val IN_WAITING_QUEUE = "in_waiting_queue"
        // const val RELEASE_DATE = "release_date"
        // const val COVER_DOWNLOAD = "cover_download"

        const val PROGRESS = "progress"
        // const val FAILED_REASON = "failed_reason"

        private val CONTENT_RANGE_LENGTH_REGEX = Regex("/([0-9]+)$")

        /**
         * 方便统一管理下载 Worker 的创建
         */
        @OptIn(ExperimentalWorkRequestBuilderApi::class)
        inline fun build(
            constraintsRequired: Boolean = true,
            action: OneTimeWorkRequest.Builder.() -> Unit = {}
        ): OneTimeWorkRequest {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true)
                .build()
            return OneTimeWorkRequestBuilder<HanimeDownloadWorker>()
                .addTag(TAG)
                .let { builder ->
                    if (constraintsRequired) {
                        builder.setConstraints(constraints)
                    } else {
                        builder
                    }
                }.setBackoffCriteria(
                    BackoffPolicy.LINEAR,
                    BACKOFF_DELAY, TimeUnit.MILLISECONDS
                // 系统中断也退避，给 Manager 留出检测 FGS 超时并暂停任务的窗口
                ).setBackoffForSystemInterruptions()
                    .apply(action).build()
        }

        fun getRunningWorkInfoCount(context: Context): Flow<Int> {
            return WorkManager.getInstance(context)
                .getWorkInfosByTagFlow(TAG)
                .map { workInfos ->
                    workInfos.count {
                        it.state == WorkInfo.State.RUNNING
                    }
                }.distinctUntilChanged()
        }
    }

    private val notificationManager = NotificationManagerCompat.from(context)

    private val hanimeName by inputData(HANIME_NAME, EMPTY_STRING)
    private val downloadUrl by inputData(DOWNLOAD_URL, EMPTY_STRING)
    private val videoType by inputData(VIDEO_TYPE, HFileManager.DEF_VIDEO_TYPE)
    private val quality by inputData(QUALITY, EMPTY_STRING)
    private val videoCode by inputData(VIDEO_CODE, EMPTY_STRING)
    private val coverUrl by inputData(COVER_URL, EMPTY_STRING)
    private val groupId by inputData(GROUP_ID, DownloadGroupEntity.DEFAULT_GROUP_ID)

    private val fastPathCancel by inputData(FAST_PATH_CANCEL, false)
    private val shouldDelete by inputData(DELETE, false)
    private val shouldRedownload by inputData(REDOWNLOAD, false)
    private val isInWaitingQueue by inputData(IN_WAITING_QUEUE, false)

    private val downloadId = Random.nextInt()

    private fun showToast(block: () -> Unit) {
        HanimeApplication.applicationScope.launch(Dispatchers.Main.immediate) {
            block()
        }
    }

    override suspend fun doWork(): Result {
        if (fastPathCancel) return Result.success()
        // 占位/删除任务只做短暂操作，无需前台服务，避免 FGS 启停重叠
        if (!shouldDelete && !isInWaitingQueue) {
            setForeground(createForegroundInfo())
        }
        return download()
    }

    /**
     * 新建视频文件（SAF 优先，否则普通文件）。文件名只使用 videoCode / 清晰度，不依赖标题。
     */
    private fun createNewDownloadTarget(): DownloadTarget? {
        val fileName = createVideoName(videoCode, quality, videoType)
        SafFileManager.getDownloadVideoFileUri(context, videoCode, fileName)?.let { uri ->
            return DownloadTarget(uri.toString(), uri, null)
        }
        val file = HFileManager.getDownloadVideoFile(
            context = context,
            videoCode = videoCode,
            quality = quality,
            suffix = videoType,
        )
        if (!file.createFileIfNotExists()) return null
        return DownloadTarget(file.toUri().toString(), null, file)
    }

    private fun isStoredTargetAccessible(target: DownloadTarget): Boolean {
        return try {
            val safUri = target.safUri
            if (safUri != null) {
                DocumentFile.fromSingleUri(context, safUri)?.exists() == true
            } else {
                target.file?.exists() == true
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun cleanupEmptyTarget(target: DownloadTarget?) {
        if (target == null) return
        try {
            val safUri = target.safUri
            if (safUri != null) {
                val doc = DocumentFile.fromSingleUri(context, safUri)
                if (doc != null && doc.length() == 0L) {
                    doc.delete()
                }
            } else {
                val file = target.file
                if (file != null && file.exists() && file.length() == 0L) {
                    HFileManager.getDownloadVideoFolder(context, videoCode).deleteRecursively()
                }
            }
        } catch (_: Throwable) {
        }
    }

    private suspend fun createNewRaf(): HanimeDownloadEntity? {
        return withContext(Dispatchers.IO) {
            var raf: RandomAccessFile? = null
            var target: DownloadTarget? = null
            try {
                target = createNewDownloadTarget()
                if (target == null) {
                    LogUtil.e(TAG, "无法创建下载文件：$videoCode")
                    return@withContext null
                }
                LogUtil.i(TAG, "下载文件：${target.uriString}")
                if (target.safUri != null) {
                    context.contentResolver.openFileDescriptor(target.safUri, "rw")?.closeQuietly()
                } else {
                    raf = target.file?.let { RandomAccessFile(it, "rwd") }
                }

                val len = fetchContentLength()
                if (len == null || len <= 0L) {
                    cleanupEmptyTarget(target)
                    return@withContext null
                }
                // 创建数据库记录
                val entity = HanimeDownloadEntity(
                    groupId = groupId,
                    coverUrl = coverUrl,
                    coverUri = null,
                    title = hanimeName,
                    addDate = System.currentTimeMillis(),
                    videoCode = videoCode,
                    videoUri = target.uriString,
                    quality = quality,
                    videoUrl = downloadUrl,
                    length = len,
                    downloadedLength = 0,
                    state = DownloadState.Queued
                )
                DatabaseRepo.HanimeDownload.insert(entity)
                // 预写入长度（只有 File 支持）
                raf?.setLength(len)
                return@withContext entity
            } catch (e: Exception) {
                if (e is CancellationException || isStopped || e.isRetryableNetworkError()) {
                    throw e
                }
                LogUtil.e(TAG, "下载失败，准备清理残留文件：$videoCode", e)
                cleanupEmptyTarget(target)
            } finally {
                raf?.closeQuietly()
            }
            null
        }
    }

    private suspend fun fetchContentLength(): Long? {
        requestContentLength(useHead = true)?.let { return it }
        return requestContentLength(useHead = false)
    }

    private suspend fun requestContentLength(useHead: Boolean): Long? {
        val requestBuilder = Request.Builder().url(downloadUrl)
        val request = if (useHead) {
            requestBuilder.head().build()
        } else {
            requestBuilder.header("Range", "bytes=0-0").get().build()
        }
        return try {
            ServiceCreator.downloadClient.newCall(request).await().use { response ->
                if (!response.isSuccessful) return@use null
                if (useHead) {
                    response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
                        ?: response.contentLengthFromContentRange()
                } else {
                    // 服务器忽略 Range 请求头时会返回 200，此时 Content-Length 即完整大小；
                    // 206 时 Content-Length 只有分片大小（恒为 1），必须解析 Content-Range。
                    if (response.code == 200) {
                        response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
                    } else {
                        response.contentLengthFromContentRange()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.isRetryableNetworkError()) throw e
            null
        }
    }

    private fun Response.contentLengthFromContentRange(): Long? {
        return header("Content-Range")
            ?.let { CONTENT_RANGE_LENGTH_REGEX.find(it)?.groupValues?.getOrNull(1) }
            ?.toLongOrNull()
            ?.takeIf { it > 0 }
    }

    private suspend fun download(): Result {
        return withContext(Dispatchers.IO) {
            // 检查是否需要重下载
            if (shouldRedownload || shouldDelete) {
                HFileManager.getDownloadVideoFolder(context, videoCode).deleteRecursively()
                DatabaseRepo.HanimeDownload.delete(videoCode)
                if (shouldDelete) {
                    return@withContext Result.success()
                }
            }
            var entity = try {
                DatabaseRepo.HanimeDownload.find(videoCode, quality) ?: run {
                    createNewRaf()
                    DatabaseRepo.HanimeDownload.find(videoCode, quality)
                        ?: return@withContext run {
                            LogUtil.d(TAG, "entity is null, create new raf failed")
                            val reason = context.getString(R.string.download_error_file_info)
                            showFailureNotification(reason)
                            showToast {
                                SonnerToast.error(
                                    context.getString(R.string.download_task_failed_s_reason_s, hanimeName, reason)
                                )
                            }
                            Result.failure(workDataOf(DownloadState.STATE to DownloadState.Failed.mask))
                        }
                }
            } catch (e: Exception) {
                if (!isStopped && e !is CancellationException && e.isRetryableNetworkError() && runAttemptCount < MAX_WORK_RETRY_COUNT) {
                    DatabaseRepo.HanimeDownload.updateUnfinishedState(
                        videoCode = videoCode,
                        quality = quality,
                        state = DownloadState.Queued,
                    )
                    return@withContext Result.retry()
                }
                throw e
            }

            if (entity.downloadedLength >= entity.length && entity.length > 0) {
                DatabaseRepo.HanimeDownload.updateProgressAndState(
                    videoCode = videoCode,
                    quality = quality,
                    downloadedLength = entity.downloadedLength,
                    state = DownloadState.Finished,
                )
                showSuccessNotification()
                return@withContext Result.success(
                    workDataOf(DownloadState.STATE to DownloadState.Finished.mask)
                )
            }

            if (entity.downloadedLength < 0 || entity.downloadedLength > entity.length) {
                entity = entity.copy(downloadedLength = 0, state = DownloadState.Queued)
                DatabaseRepo.HanimeDownload.updateProgressAndState(
                    videoCode = videoCode,
                    quality = quality,
                    downloadedLength = 0L,
                    state = DownloadState.Queued,
                )
            }

            if (entity.coverUri == null) {
                updateCoverImage(entity)
            }
            if (isInWaitingQueue) {
                DatabaseRepo.HanimeDownload.updateUnfinishedState(
                    videoCode = videoCode,
                    quality = quality,
                    state = DownloadState.Queued,
                )
                return@withContext Result.success()
            }

            // 目标文件以数据库里的实际 URI 为准：续传不再按标题重新拼文件名，兼容新旧命名且避免 SAF 重名副本；
            // 若未完成文件已被外部手动删除，则重建新目标并归零进度从头续下。
            val target = entity.videoUri.takeIf { it.isNotBlank() }
                ?.let(::downloadTargetFromStoredUri)
                ?.takeIf(::isStoredTargetAccessible)
                ?: createNewDownloadTarget()?.also { created ->
                    entity = entity.copy(videoUri = created.uriString, downloadedLength = 0L)
                    DatabaseRepo.HanimeDownload.updateVideoUri(videoCode, quality, created.uriString)
                    DatabaseRepo.HanimeDownload.updateProgressAndState(
                        videoCode = videoCode,
                        quality = quality,
                        downloadedLength = 0L,
                        state = DownloadState.Queued,
                    )
                    LogUtil.i(TAG, "已记录实际下载文件 URI：videoCode=$videoCode, uri=${created.uriString}")
                }
            if (target == null) {
                LogUtil.e(TAG, "无法创建或定位下载文件：videoCode=$videoCode")
                val reason = context.getString(R.string.download_error_file_info)
                showFailureNotification(reason)
                showToast {
                    SonnerToast.error(
                        context.getString(R.string.download_task_failed_s_reason_s, hanimeName, reason)
                    )
                }
                return@withContext Result.failure(
                    workDataOf(DownloadState.STATE to DownloadState.Failed.mask)
                )
            }
            val safUri = target.safUri
            val file = target.file

            var downloadedLength = entity.downloadedLength
            val needRange = downloadedLength > 0
            var raf: RandomAccessFile? = null
            var safPfd: ParcelFileDescriptor? = null
            var safChannel: FileChannel? = null
            var response: Response? = null
            var body: ResponseBody? = null
            var bodyStream: InputStream? = null
            var callCancelHandle: DisposableHandle? = null

            var result: Result = Result.failure(
                workDataOf(DownloadState.STATE to DownloadState.Failed.mask)
            )
            var shouldRetry = false

            try {
                if (safUri != null) {
                    safPfd = context.contentResolver.openFileDescriptor(safUri, "rw")
                    safChannel = safPfd?.fileDescriptor?.let { FileOutputStream(it).channel }
                        ?: throw IOException("Open SAF file failed")
                    if (downloadedLength > safChannel.size()) {
                        downloadedLength = safChannel.size()
                    }
                    safChannel.position(downloadedLength)
                } else {
                    raf = RandomAccessFile(requireNotNull(file), "rwd")
                    if (needRange) raf.seek(downloadedLength)
                }
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var delayTime = 0L
                var retryCount = 0

                while (downloadedLength < entity.length) {
                    if (isStopped || !isActive) {
                        throw CancellationException("Download stopped")
                    }
                    val requestNeedRange = downloadedLength > 0
                    val requestBuilder = Request.Builder().url(downloadUrl).get()
                    if (requestNeedRange) requestBuilder.header("Range", "bytes=$downloadedLength-")
                    val request = requestBuilder.build()
                    val call = ServiceCreator.downloadClient.newCall(request)
                    callCancelHandle?.dispose()
                    callCancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                        if (cause != null) call.cancel()
                    }
                    response = call.await()

                    // 服务器不支持断点续传时会忽略 Range 请求头，直接返回 200 和完整内容，
                    // 此时应放弃断点从头写入，而不是判定失败导致后续重试一直失败。
                    if (requestNeedRange && response.code == 200) {
                        LogUtil.i(TAG, "download: server ignored Range header (200), restart from beginning")
                        downloadedLength = 0
                        raf?.seek(0L)
                        safChannel?.position(0L)
                    } else if (requestNeedRange && response.code == 416) {
                        // 断点不可满足（例如远端文件变化），放弃断点并重发不带 Range 的请求。
                        LogUtil.i(TAG, "download: 416 Range Not Satisfiable, restart from beginning")
                        downloadedLength = 0
                        raf?.seek(0L)
                        safChannel?.position(0L)
                        response.closeQuietly()
                        response = null
                        continue
                    }

                    val canWrite = if (requestNeedRange) {
                        response.code == 206 || response.code == 200
                    } else {
                        response.isSuccessful
                    }
                    if (!canWrite) {
                        val reason = response.toDownloadErrorMessage()
                        result = Result.failure(workDataOf(DownloadState.STATE to DownloadState.Failed.mask))
                        showFailureNotification(reason)
                        showToast {
                            SonnerToast.error(context.getString(R.string.download_task_failed_s_reason_s, hanimeName, reason))
                        }
                        return@withContext result
                    }

                    body = response.body
                    val responseBody = body
                    bodyStream = responseBody.byteStream()
                    var len: Int = bodyStream.read(buffer)

                    try {
                        while (len != -1) {
                            if (isStopped || !isActive) {
                                throw CancellationException("Download stopped")
                            }
                            if (raf != null) {
                                raf.write(buffer, 0, len)
                            } else if (safChannel != null) {
                                safChannel.writeFully(buffer, len)
                            }
                            downloadedLength += len

                            if (System.currentTimeMillis() - delayTime > RESPONSE_INTERVAL) {
                                val progress = (downloadedLength * 100 / entity.length).coerceAtMost(100)
                                setProgress(workDataOf(PROGRESS to progress.toInt()))
                                updateDownloadNotification(progress.toInt())
                                DatabaseRepo.HanimeDownload.updateProgressAndState(
                                    videoCode = videoCode,
                                    quality = quality,
                                    downloadedLength = downloadedLength,
                                    state = DownloadState.Downloading,
                                )
                                delayTime = System.currentTimeMillis()
                            }
                            len = bodyStream.read(buffer)
                        }
                    } catch (e: IOException) {
                        if (isStopped || !isActive || !e.isStreamResetCancel() || retryCount >= MAX_STREAM_RETRY_COUNT) {
                            throw e
                        }
                        retryCount++
                        response.closeQuietly()
                        body.closeQuietly()
                        bodyStream.closeQuietly()
                        response = null
                        body = null
                        bodyStream = null
                        continue
                    }

                    break
                }

                if (downloadedLength < entity.length) {
                    throw IOException("Download incomplete: $downloadedLength/${entity.length}")
                }

                result = Result.success(
                    workDataOf(DownloadState.STATE to DownloadState.Finished.mask)
                )
                showSuccessNotification()

            } catch (e: Exception) {
                if (e is CancellationException || isStopped) {
                    result = Result.success(
                        workDataOf(DownloadState.STATE to DownloadState.Paused.mask)
                    )
                    cancelDownloadNotification()
                    showToast { SonnerToast.info(R.string.download_error_cancelled) }
                } else if (e.isRetryableNetworkError() && runAttemptCount < MAX_WORK_RETRY_COUNT) {
                    shouldRetry = true
                    result = Result.retry()
                    val reason = e.toDownloadErrorMessage()
                    showRetryNotification(reason)
                    showToast {
                        SonnerToast.warning(context.getString(R.string.download_task_retrying_s_reason_s, hanimeName, reason))
                    }
                } else {
                    result = Result.failure(
                        workDataOf(DownloadState.STATE to DownloadState.Failed.mask)
                    )
                    val reason = e.toDownloadErrorMessage()
                    showFailureNotification(reason)
                    LogUtil.e(TAG, "下载任务失败：${entity.videoCode}", e)
                    showToast {
                        SonnerToast.error(context.getString(R.string.download_task_failed_s_reason_s, hanimeName, reason))
                    }
                }
            } finally {
                callCancelHandle?.dispose()
                val finalState = if (shouldRetry) {
                    DownloadState.Queued
                } else {
                    DownloadState.from(
                        result.outputData.getInt(DownloadState.STATE, DownloadState.Unknown.mask)
                    )
                }
                withContext(NonCancellable) {
                    try {
                        DatabaseRepo.HanimeDownload.updateProgressAndState(
                            videoCode = videoCode,
                            quality = quality,
                            downloadedLength = downloadedLength,
                            state = finalState,
                        )
                    } catch (e: Exception) {
                        LogUtil.e(TAG, "保存下载最终状态失败：$videoCode", e)
                    }
                }
                raf?.closeQuietly()
                safChannel?.closeQuietly()
                safPfd?.closeQuietly()
                response?.closeQuietly()
                body?.closeQuietly()
                bodyStream?.closeQuietly()
            }
            return@withContext result
        }
    }

    private fun IOException.isStreamResetCancel(): Boolean {
        return message?.contains("stream was reset: CANCEL", ignoreCase = true) == true
    }

    private fun Exception.isRetryableNetworkError(): Boolean {
        return this is UnknownHostException ||
                this is SocketTimeoutException ||
                this is ConnectException ||
                this is SocketException ||
                (this is IOException && message.equals("Canceled", ignoreCase = true).not())
    }

    private fun Exception.toDownloadErrorMessage(): String {
        return when (this) {
            is UnknownHostException -> context.getString(R.string.download_error_dns)
            is SocketTimeoutException -> context.getString(R.string.download_error_timeout)
            is ConnectException -> context.getString(R.string.download_error_connect)
            is SocketException -> context.getString(R.string.download_error_network)
            is IOException -> {
                val rawMessage = message.orEmpty()
                when {
                    rawMessage.contains("No space", ignoreCase = true) ||
                            rawMessage.contains("Permission", ignoreCase = true) ||
                            rawMessage.contains("Open SAF file failed", ignoreCase = true) -> {
                        context.getString(R.string.download_error_storage)
                    }
                    rawMessage.contains("Download incomplete", ignoreCase = true) -> {
                        context.getString(R.string.download_error_network)
                    }
                    else -> context.getString(R.string.download_error_network)
                }
            }
            else -> localizedMessage?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.unknown_download_error)
        }
    }

    private fun Response.toDownloadErrorMessage(): String {
        return when {
            code in 500..599 -> context.getString(R.string.download_error_network)
            code == 401 || code == 403 || code == 404 ->
                context.getString(R.string.download_error_link_invalid)
            else -> message.takeIf { it.isNotBlank() } ?: context.getString(R.string.unknown_download_error)
        }
    }

    private fun FileChannel.writeFully(buffer: ByteArray, length: Int) {
        val byteBuffer = ByteBuffer.wrap(buffer, 0, length)
        while (byteBuffer.hasRemaining()) {
            write(byteBuffer)
        }
    }

    private fun CoroutineScope.updateCoverImage(entity: HanimeDownloadEntity) {
        launch {
            runCatching {
                val imgRes = HImageLoader.execute(entity.coverUrl)
                val drawable = imgRes.image?.asDrawable(context.resources)
                val (os, uri) = SafFileManager.openOutputStreamForCover(
                    context, entity.videoCode
                )
                val isSuccess = os?.use { out -> drawable?.saveTo(out) == true } ?: false
                if (isSuccess && uri != null) {
                    val coverUriStr = uri.toString()
                    DatabaseRepo.HanimeDownload.updateCoverUri(
                        videoCode = entity.videoCode,
                        quality = entity.quality,
                        coverUri = coverUriStr,
                    )
                    entity.coverUri = coverUriStr
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                LogUtil.w(TAG, "下载封面失败：${entity.videoCode}", e)
            }
        }
    }

    private fun createDownloadNotification(progress: Int = 0): Notification {
        return NotificationCompat.Builder(context, DOWNLOAD_NOTIFICATION_CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher_new)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(context.getString(R.string.downloading_s, hanimeName))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentText("$progress%")
            .setProgress(100, progress, false)
            .build()
    }

    private fun cancelDownloadNotification() {
        notificationManager.cancel(downloadId)
    }

    @SuppressLint("MissingPermission")
    private fun updateDownloadNotification(progress: Int) {
        notificationManager.notify(downloadId, createDownloadNotification(progress))
    }

    private fun createForegroundInfo(progress: Int = 0): ForegroundInfo {
        val notification = createDownloadNotification(progress)
        return ForegroundInfo(
            downloadId, notification,
            // #issue-34: 這裡的參數是為了讓 Android 14 以上的系統可以正常顯示前景通知
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    @SuppressLint("MissingPermission")
    private fun showSuccessNotification() {
        notificationManager.notify(
            downloadId, NotificationCompat.Builder(context, DOWNLOAD_NOTIFICATION_CHANNEL)
                .setSmallIcon(R.drawable.ic_check_circle)
                .setContentTitle(context.getString(R.string.download_task_completed))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentText(context.getString(R.string.download_completed_s, hanimeName))
                .build()
        )
    }

    @SuppressLint("MissingPermission")
    private fun showFailureNotification(errMsg: String? = null) {
        notificationManager.notify(
            downloadId, NotificationCompat.Builder(context, DOWNLOAD_NOTIFICATION_CHANNEL)
                .setSmallIcon(R.drawable.ic_cancel_circle)
                .setContentTitle(context.getString(R.string.download_task_failed))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentText(
                    context.getString(
                        R.string.download_task_failed_s_reason_s,
                        hanimeName, errMsg ?: context.getString(R.string.unknown_download_error)
                    )
                )
                .build()
        )
    }

    @SuppressLint("MissingPermission")
    private fun showRetryNotification(reason: String) {
        notificationManager.notify(
            downloadId, NotificationCompat.Builder(context, DOWNLOAD_NOTIFICATION_CHANNEL)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(context.getString(R.string.download_task_retrying))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentText(
                    context.getString(
                        R.string.download_task_retrying_s_reason_s,
                        hanimeName, reason
                    )
                )
                .build()
        )
    }
}
