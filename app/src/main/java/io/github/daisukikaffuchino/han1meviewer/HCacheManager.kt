package io.github.daisukikaffuchino.han1meviewer

import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository

import android.content.Context
import io.github.daisukikaffuchino.utils.LogUtil
import androidx.annotation.WorkerThread
import io.github.daisukikaffuchino.han1meviewer.logic.DatabaseRepo
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo
import io.github.daisukikaffuchino.han1meviewer.util.SafFileManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * @project Han1meViewer
 * @author Yenaly Liew
 * @since 2025/3/5 20:11
 */
object HCacheManager {

    private const val CACHE_INFO_FILE = "info.json"
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _storageSwitchNotice = MutableStateFlow(false)
    val storageSwitchNotice = _storageSwitchNotice.asStateFlow()

    /**
     * 在应用级 IO 作用域中异步落盘 `info.json`，避免阻塞点击下载入队响应，
     * 也避免离开视频页后页面协程取消导致元数据未写完。
     */
    fun saveHanimeVideoInfoDetached(context: Context, videoCode: String, info: HanimeVideo) {
        val appContext = context.applicationContext
        cacheScope.launch {
            try {
                saveHanimeVideoInfo(appContext, videoCode, info)
            } catch (e: Throwable) {
                LogUtil.e("FileSave", "Detached save video info failed for $videoCode", e)
            }
        }
    }

    /**
     * 保存 HanimeVideo 信息，用于下载后直接在 APP 内观看
     */
    @OptIn(ExperimentalSerializationApi::class)
    @WorkerThread
    suspend fun saveHanimeVideoInfo(context: Context, videoCode: String, info: HanimeVideo) {
        val folder = HFileManager.getDownloadVideoFolder(context, videoCode) // 已封装 SAF/普通路径
        val cacheFile = File(folder, CACHE_INFO_FILE)
        val cacheUri = SafFileManager.getDownloadVideoFileUri(context, videoCode, CACHE_INFO_FILE)

        try {
            if (cacheUri != null) {
                // --- SAF 写入 ---
                context.contentResolver.openOutputStream(cacheUri, "rwt")?.use { os ->
                    HJson.encodeToStream(info, os)
                    LogUtil.d("FileSave", "✅ SAF write completed")
                } ?: throw IOException("无法打开 SAF Uri 输出流: $cacheUri")
            } else {
                LogUtil.d("FileSave", "📝 Using regular file write method")
                // --- 普通文件写入 ---
                cacheFile.atomicWrite { outputStream ->
                    HJson.encodeToStream(info, outputStream)
                    LogUtil.d("FileSave", "✅ Regular write completed")
                }
            }

            LogUtil.i("FileSave", "✅ Save video info OK: ${cacheFile.absolutePath}\n${info}")

        } catch (e: IOException) {
            val errorMsg = e.message.orEmpty()
            val isPathRelatedError = (errorMsg.contains("ENOENT") ||
                    errorMsg.contains("EEXIST") ||
                    errorMsg.contains("Permission denied") ||
                    errorMsg.contains("failed"))
            val shouldSwitch = isPathRelatedError && !SettingsRepository.isUsePrivateStorage

            if (shouldSwitch) {
                notifyStorageSwitch()
                LogUtil.w("FileSave", "⛔ 写入失败 (${e.message})，切换为私有路径")
                SettingsRepository.setUsePrivateStorage(true)
                return saveHanimeVideoInfo(context, videoCode, info) // ⬅️ 重试一次
            }

            LogUtil.e("FileSave", "❌ Save video info failed: ${cacheFile.absolutePath}", e)
            throw e
        } catch (e: Exception) {
            LogUtil.e("FileSave", "❌ Unexpected error: ${cacheFile.absolutePath}", e)
            throw e
        }
    }
    private fun notifyStorageSwitch() {
        _storageSwitchNotice.value = true
    }

    fun dismissStorageSwitchNotice() {
        _storageSwitchNotice.value = false
    }

    // 缓解写入冲突 (仅 File 模式下用)
    private fun File.atomicWrite(block: (OutputStream) -> Unit) {
        parentFile?.mkdirs()
        val tempFile = File("$absolutePath.tmp")
        if (tempFile.exists()) tempFile.delete()
        if (this.exists()) this.delete()
        try {
            FileOutputStream(tempFile,false).use { fos ->
                block(fos)
                fos.fd.sync()
            }
            if (!tempFile.renameTo(this)) {
                tempFile.copyTo(this, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    /**
     * 加载 HanimeVideo 信息，用于下载后直接在 APP 内观看
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun loadHanimeVideoInfo(context: Context, videoCode: String): Flow<HanimeVideo?> {
        return flow {
            val entity = DatabaseRepo.HanimeDownload.find(videoCode)
            if (entity != null) {
                val folder = HFileManager.getDownloadVideoFolder(context, videoCode)
                val cacheFile = File(folder, CACHE_INFO_FILE)
                val cacheUri = SafFileManager.getDownloadVideoFileUri(context, videoCode, CACHE_INFO_FILE)
                val info = kotlin.runCatching {
                    when {
                        cacheUri != null -> context.contentResolver.openInputStream(cacheUri)?.use {
                            HJson.decodeFromStream<HanimeVideo?>(it)
                        }
                        cacheFile.exists() -> cacheFile.inputStream().use {
                            HJson.decodeFromStream<HanimeVideo?>(it)
                        }
                        else -> null
                    }
                }.getOrNull()
                emit(
                    info?.copy(
                        videoUrls = linkedMapOf(
                            entity.quality to HanimeLink(
                                entity.videoUri, HFileManager.DEF_VIDEO_TYPE
                            )
                        ),
                        coverUrl = entity.coverUri ?: entity.coverUrl
                    )
                )
            } else {
                emit(null)
            }
        }.flowOn(Dispatchers.IO)
    }
}
