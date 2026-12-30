package io.github.daisukikaffuchino.han1meviewer.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import io.github.daisukikaffuchino.utils.LogUtil
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import io.github.daisukikaffuchino.han1meviewer.APP_NAME
import io.github.daisukikaffuchino.han1meviewer.HFileManager.DEF_VIDEO_COVER_TYPE
import io.github.daisukikaffuchino.han1meviewer.HFileManager.HANIME_DOWNLOAD_FOLDER
import io.github.daisukikaffuchino.han1meviewer.HFileManager.createVideoCoverName
import io.github.daisukikaffuchino.han1meviewer.HFileManager.getAppDownloadFolder
import io.github.daisukikaffuchino.han1meviewer.HFileManager.getDownloadVideoCoverFile
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.dao.download.HanimeDownloadDao
import io.github.daisukikaffuchino.han1meviewer.logic.entity.download.HanimeDownloadEntity
import io.github.daisukikaffuchino.han1meviewer.logic.state.DownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * SAF (Storage Access Framework)
 * @author misaka10032w
 * @time 2025/08/16
 * 提供通过Android存储访问框架(SAF)进行文件操作的封装，主要功能包括：
 * - 管理持久化的URI权限
 * - 创建和维护应用下载目录结构
 * - 提供视频和封面文件的读写操作
 * - 自动处理.nomedia文件防止媒体扫描
 * - 支持MIME类型自动识别
 *
 * 目录结构：
 * /选择的目录/
 *   └── [HANIME_DOWNLOAD_FOLDER]
 *       └── {videoCode}/  (单个视频存储目录)
 *           ├── video文件
 *           └── cover文件
 *
 * 注意：所有操作需要已获取有效的URI权限
 */
object SafFileManager {

    const val KEY_TREE_URI = "saf_download_path"
    private const val TAG = "SafFileManager"
    private const val NO_MEDIA_NAME = ".nomedia"
    private const val NO_MEDIA_MIME = "application/octet-stream"
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "flv", "mov", "webm")
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

    /**
     * 匹配 DocumentsProvider 对重名 .nomedia 自动改名产生的副本，
     * 如 " (1).nomedia"、"(2).nomedia"、".nomedia (3)"。
     */
    private val noMediaDupRegex = Regex("""^\s*\(\d+\)\.nomedia$|^\.nomedia\s*\(\d+\)$""")

    /**
     * 串行化 SAF 目录创建与 .nomedia 检查/创建，避免并发下载竞态产生重名副本。
     */
    private val safFolderLock = Any()

    internal fun isDuplicateNoMediaName(name: String): Boolean {
        return name != NO_MEDIA_NAME && noMediaDupRegex.matches(name)
    }

    private fun isSafReady(): Boolean = !SettingsRepository.safDownloadPath.isNullOrBlank()
    fun buildOpenDirectoryIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra("android.provider.extra.SHOW_ADVANCED", true)
        }
    }

    /**
     * 持久化保存 URI 权限并将 URI 存储到设置仓储中。
     *
     * @param context 上下文对象，用于获取ContentResolver
     * @param data 包含URI数据的Intent对象，通常来自ActivityResult回调
     */
    suspend fun persistUriPermission(context: Context, data: Intent?) {
        val treeUri = data?.data ?: return
        val contentResolver = context.contentResolver
        val flags = (Intent.FLAG_GRANT_READ_URI_PERMISSION
                or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        contentResolver.takePersistableUriPermission(treeUri, flags)
        SettingsRepository.setDownloadStorage(usePrivate = false, path = treeUri.toString())
    }

    /**
     * 获取已保存的URI。
     *
     * @return 从Preferences中读取的URI字符串转换而成的Uri对象，若未保存则返回null
     */
    fun getSavedUri(): Uri? {
        val uriStr = SettingsRepository.safDownloadPath
        return uriStr?.toUri()
    }

    /**
     * 获取应用下载目录（使用Storage Access Framework）。
     *
     * 1. 检查SAF是否已初始化（已授权URI）
     * 2. 从Preferences获取保存的URI并验证有效性
     *
     * 注意：不在用户选择的根目录创建 .nomedia，避免隐藏无关媒体文件；
     * .nomedia 由 [getDownloadVideoFolderSaf] 创建在应用自己的下载目录中。
     *
     * @return 有效的下载目录DocumentFile对象，若未准备就绪或URI无效则返回null
     */
    fun getAppDownloadFolderSaf(context: Context): DocumentFile? {
        if (!isSafReady()) return null
        val uri = runCatching { SettingsRepository.safDownloadPath?.toUri() }.getOrNull() ?: return null
        val tree = DocumentFile.fromTreeUri(context, uri) ?: return null
        if (!tree.isDirectory) return null
        return tree
    }

    /**
     * 获取指定视频代码对应的下载目录（自动创建嵌套目录结构）
     *
     * 目录结构：/SAF根目录/[HANIME_DOWNLOAD_FOLDER]/[videoCode]/
     * 会在应用自己的 [HANIME_DOWNLOAD_FOLDER] 目录及视频目录中创建 .nomedia 防止媒体扫描
     *
     * @param videoCode 视频唯一标识码
     * @return 视频存储目录DocumentFile对象，若根目录无效或创建失败则返回null
     */
    fun getDownloadVideoFolderSaf(context: Context, videoCode: String): DocumentFile? {
        synchronized(safFolderLock) {
            val root = getAppDownloadFolderSaf(context) ?: return null
            val hanime = root.ensureChildDir(HANIME_DOWNLOAD_FOLDER) ?: return null
            hanime.ensureNoMedia()
            val videoDir = hanime.ensureChildDir(videoCode) ?: return null
            videoDir.ensureNoMedia()
            return videoDir
        }
    }

    /**
     * 获取或创建视频封面文件DocumentFile对象
     *
     * @param videoCode 视频唯一标识码
     * @param suffix 封面文件后缀（默认[DEF_VIDEO_COVER_TYPE]）
     * @return 封面文件DocumentFile对象，若目录无效或创建失败则返回null
     */
    fun getDownloadVideoCoverDoc(
        context: Context,
        videoCode: String,
        suffix: String = DEF_VIDEO_COVER_TYPE
    ): DocumentFile? {
        val dir = getDownloadVideoFolderSaf(context, videoCode) ?: return null
        val name = createVideoCoverName(suffix)
        dir.findFile(name)?.let { return it }
        val created = dir.createFile(mimeForExt(suffix), name) ?: return null
        if (created.name != name) {
            LogUtil.w(TAG, "⚠️ DocumentsProvider 改写了封面文件名：requested=$name, actual=${created.name}")
        }
        return created
    }

    /**
     * 获取封面文件的输出流和URI（支持SAF和传统文件系统）
     *
     * @param videoCode 视频唯一标识码
     * @param suffix 封面文件后缀（默认[DEF_VIDEO_COVER_TYPE]）
     * @return Pair包含输出流和URI，若创建失败则返回Pair(null, null)
     */
    fun openOutputStreamForCover(
        context: Context,
        videoCode: String,
        suffix: String = DEF_VIDEO_COVER_TYPE
    ): Pair<OutputStream?, Uri?> {
        return if (isSafReady()) {
            val doc = getDownloadVideoCoverDoc(context, videoCode, suffix) ?: return Pair(
                null,
                null
            )
            val os = context.contentResolver.openOutputStream(doc.uri, "rwt")
            Pair(os, doc.uri)
        } else {
            val file = getDownloadVideoCoverFile(context, videoCode, suffix)
            file.parentFile?.mkdirs()
            Pair(FileOutputStream(file), file.toUri())
        }
    }

    /**
     * 确保当前目录下存在指定名称的子目录（不存在则创建）。
     *
     * @param name 子目录名称
     * @return 存在的或新建的子目录DocumentFile对象，若已存在同名文件（非目录）则返回null
     */
    private fun DocumentFile.ensureChildDir(name: String): DocumentFile? {
        findFile(name)?.let { return if (it.isDirectory) it else null }
        return createDirectory(name)
    }

    /**
     * 确保当前目录下存在 .nomedia 文件（不存在则创建），并清理历史遗留的重名副本。
     */
    private fun DocumentFile.ensureNoMedia() {
        synchronized(safFolderLock) {
            try {
                val children = listFiles()
                children.forEach { child ->
                    val name = child.name ?: return@forEach
                    if (child.isFile && isDuplicateNoMediaName(name)) {
                        child.delete()
                    }
                }
                if (children.none { it.name == NO_MEDIA_NAME }) {
                    val created = createFile(NO_MEDIA_MIME, NO_MEDIA_NAME)
                    if (created != null && created.name != NO_MEDIA_NAME) {
                        // 被 DocumentsProvider 改名说明目录中其实已有 .nomedia（被列表隐藏），删掉多余副本
                        created.delete()
                    }
                }
            } catch (e: Exception) {
                LogUtil.w(TAG, "⚠️ ensureNoMedia 失败: ${e.message}")
            }
        }
    }

    /**
     * 获取视频文件的 DocumentFile（适用于SAF存储）。
     *
     * DocumentsProvider 可能改写名称（截断、去重），调用方应以返回的实际 URI 为准。
     */
    fun getDownloadVideoFileDoc(
        context: Context,
        videoCode: String,
        fileName: String
    ): DocumentFile? {
        if (!isSafReady()) return null
        return synchronized(safFolderLock) {
            val videoDir = getDownloadVideoFolderSaf(context, videoCode) ?: return@synchronized null
            val ext = fileName.substringAfterLast('.', "")
            val mimeType = mimeForExt(ext)
            val target = videoDir.findFile(fileName)
                ?: videoDir.createFile(mimeType, fileName)
                ?: return@synchronized null
            if (target.name != fileName) {
                LogUtil.w(TAG, "⚠️ DocumentsProvider 改写了文件名：requested=$fileName, actual=${target.name}")
            }
            target
        }
    }

    /**
     * 获取视频文件的Uri（适用于SAF存储）
     *
     * @param videoCode 视频唯一标识码
     * @param fileName 目标文件名（包含扩展名）
     * @return 文件Uri，若使用私有存储或创建失败则返回null
     *
     * 目录结构：/SAF根目录/HANIME_DOWNLOAD_FOLDER/{videoCode}/{fileName}
     */
    fun getDownloadVideoFileUri(
        context: Context,
        videoCode: String,
        fileName: String
    ): Uri? = getDownloadVideoFileDoc(context, videoCode, fileName)?.uri

    /**
     * 根据文件扩展名获取对应的MIME类型
     *
     * @param ext 文件扩展名（不包含点）
     * @return 对应的MIME类型字符串，未知类型默认返回application/octet-stream
     */
    private fun mimeForExt(ext: String): String = when (ext.lowercase()) {
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }

    /**
     * 将应用私有目录中的所有下载文件迁移至 SAF 自定义目录。
     *
     * 仅当某视频目录内所有文件均创建成功且拷贝字节数与源文件一致时才删除原目录；
     * 任意文件失败均保留原目录，避免数据丢失。
     *
     * @param context Context
     * @param dao 用于迁移完成后刷新数据库中文件 URI 路径
     * @param onProgress 进度回调 (已处理目录数, 总目录数)
     * @param onComplete 结束回调 (成功目录数, 失败目录数, 总目录数；`total == -1` 表示权限/目录错误)
     */
    fun migratePrivateToSaf(
        context: Context,
        dao: HanimeDownloadDao? = null,
        onProgress: ((migrated: Int, total: Int) -> Unit)? = null,
        onComplete: ((migrated: Int, failed: Int, total: Int) -> Unit)? = null,
    ) = CoroutineScope(Dispatchers.IO).launch {
        suspend fun notifyComplete(migrated: Int, failed: Int, total: Int) {
            withContext(Dispatchers.Main) {
                if (onComplete != null) {
                    onComplete.invoke(migrated, failed, total)
                } else {
                    onProgress?.invoke(migrated, total)
                }
            }
        }

        val privateFolder =
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), APP_NAME)
        val hanimeDownloadFolder = File(privateFolder, HANIME_DOWNLOAD_FOLDER)

        if (!hanimeDownloadFolder.exists() || !hanimeDownloadFolder.isDirectory) {
            LogUtil.e("Migrate", "hanime_download 文件夹不存在")
            notifyComplete(migrated = 0, failed = 0, total = 0)
            return@launch
        }

        val treeUri = SettingsRepository.safDownloadPath?.toUri()
        if (treeUri == null) {
            LogUtil.e("Migrate", "SAF treeUri 为空")
            notifyComplete(migrated = 0, failed = 0, total = -1)
            return@launch
        }

        val rootDocFile = DocumentFile.fromTreeUri(context, treeUri)
        if (rootDocFile == null) {
            LogUtil.e("Migrate", "无法获取 DocumentFile 根目录")
            notifyComplete(migrated = 0, failed = 0, total = -1)
            return@launch
        }

        val hanimeDownloadDoc = synchronized(safFolderLock) {
            rootDocFile.ensureChildDir(HANIME_DOWNLOAD_FOLDER)
        }

        if (hanimeDownloadDoc == null) {
            LogUtil.e("Migrate", "创建/获取 HANIME_DOWNLOAD_FOLDER 失败")
            notifyComplete(migrated = 0, failed = 0, total = -1)
            return@launch
        }
        hanimeDownloadDoc.ensureNoMedia()

        val folders = hanimeDownloadFolder.listFiles { it.isDirectory } ?: arrayOf()
        val total = folders.size
        if (total == 0) {
            notifyComplete(migrated = 0, failed = 0, total = 0)
            return@launch
        }

        var migrated = 0
        var failed = 0
        var processed = 0

        LogUtil.d("Migrate", "开始迁移，总文件夹数: $total")

        try {
            for (folder in folders) {
                LogUtil.d("Migrate", "正在迁移文件夹: ${folder.name}")
                var folderSucceeded = true

                var folderDoc = hanimeDownloadDoc.findFile(folder.name)
                if (folderDoc == null) {
                    folderDoc = hanimeDownloadDoc.createDirectory(folder.name)
                    if (folderDoc == null) {
                        LogUtil.e("Migrate", "创建视频文件夹失败: ${folder.name}")
                        folderSucceeded = false
                    }
                }

                if (folderSucceeded && folderDoc != null) {
                    val files = folder.listFiles()
                        ?.filter { it.isFile && it.name != NO_MEDIA_NAME }
                        .orEmpty()

                    for (file in files) {
                        val existingFile = folderDoc.findFile(file.name)
                        if (existingFile != null) {
                            if (!existingFile.delete() && folderDoc.findFile(file.name) != null) {
                                LogUtil.e("Migrate", "删除冲突文件失败: ${file.name}")
                                folderSucceeded = false
                                continue
                            }
                            LogUtil.d("Migrate", "删除冲突文件: ${file.name}")
                        }

                        val mimeType = mimeForExt(file.extension.lowercase())
                        val newFile = folderDoc.createFile(mimeType, file.name)
                        if (newFile == null) {
                            LogUtil.e("Migrate", "创建文件失败: ${file.name}")
                            folderSucceeded = false
                            continue
                        }

                        val expectedBytes = file.length()
                        val copiedBytes = try {
                            file.inputStream().use { input ->
                                val output = context.contentResolver.openOutputStream(newFile.uri)
                                    ?: throw IOException("openOutputStream returned null for ${file.name}")
                                output.use { out ->
                                    val copied = input.copyTo(out)
                                    out.flush()
                                    copied
                                }
                            }
                        } catch (e: Exception) {
                            LogUtil.e("Migrate", "复制文件出错: ${file.name}", e)
                            try {
                                newFile.delete()
                            } catch (_: Exception) {
                            }
                            -1L
                        }

                        if (copiedBytes != expectedBytes) {
                            LogUtil.e(
                                "Migrate",
                                "迁移字节数不一致: ${file.name} (expected=$expectedBytes, copied=$copiedBytes)",
                            )
                            if (copiedBytes >= 0L) {
                                try {
                                    newFile.delete()
                                } catch (_: Exception) {
                                }
                            }
                            folderSucceeded = false
                        } else {
                            LogUtil.d("Migrate", "已迁移文件: ${file.name}")
                        }
                    }
                }

                if (folderSucceeded && folderDoc != null) {
                    folderDoc.ensureNoMedia()
                    folder.deleteRecursively()
                    migrated++
                    LogUtil.d("Migrate", "已完成文件夹: ${folder.name} ($migrated/$total)")
                } else {
                    failed++
                    LogUtil.e("Migrate", "文件夹迁移失败，已保留原目录: ${folder.name}")
                }

                processed++
                withContext(Dispatchers.Main) {
                    onProgress?.invoke(processed, total)
                }
            }

            if (dao != null && migrated > 0) {
                try {
                    scanAndImportHanimeDownloads(context, dao)
                } catch (e: Exception) {
                    LogUtil.e("saf", e.message.toString())
                }
            }

            LogUtil.d("Migrate", "迁移结束: migrated=$migrated, failed=$failed, total=$total")
            notifyComplete(migrated = migrated, failed = failed, total = total)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e("Migrate", "迁移过程发生未预期异常", e)
            val remainingFailed = (total - migrated).coerceAtLeast(failed)
            notifyComplete(migrated = migrated, failed = remainingFailed, total = total)
        }
    }

    /**
     * 扫描自定义目录中的所有符合规则的视频文件夹并导入数据库
     * @param context Context
     * @param dao 用于升级数据库中文件uri路径
     */
    suspend fun scanAndImportHanimeDownloads(
        context: Context,
        dao: HanimeDownloadDao
    ) {
        val treeUri = SettingsRepository.safDownloadPath?.toUri() ?: return
        val rootDocFile = DocumentFile.fromTreeUri(context, treeUri) ?: return
        val hanimeDownloadDoc = rootDocFile.findFile(HANIME_DOWNLOAD_FOLDER) ?: return

        hanimeDownloadDoc.listFiles()
            .filter { it.isDirectory }
            .forEach { folderDoc ->
                val videoCode = folderDoc.name ?: return@forEach

                try {
                    // 加载元数据
                    val infoFile = folderDoc.findFile("info.json") ?: return@forEach

                    context.contentResolver.openInputStream(infoFile.uri)?.use readInfo@{ input ->
                        val json = input.bufferedReader().use { it.readText() }
                        val jsonObj =
                            kotlinx.serialization.json.Json.parseToJsonElement(json).jsonObject

                        val title = jsonObj["title"]?.jsonPrimitive?.content ?: ""
                        val coverUrl = jsonObj["coverUrl"]?.jsonPrimitive?.content ?: ""
                        val addDate = System.currentTimeMillis()
                        val videoUrls = jsonObj["videoUrls"]?.jsonObject

                        // 获取视频文件的 DocumentFile（缺失或 0 字节时跳过，避免覆盖已有记录或插入坏记录）
                        val files = folderDoc.listFiles()
                        val videoFile = files.firstOrNull { file ->
                            file.isFile &&
                                file.name?.substringAfterLast('.', "")?.lowercase() in VIDEO_EXTENSIONS &&
                                documentSize(context, file.uri) != 0L
                        }
                        if (videoFile == null) {
                            LogUtil.w("ImportHanime", "跳过缺失或空视频文件目录: $videoCode")
                            return@readInfo
                        }
                        // 新文件名格式：{videoCode}_{quality}.{suffix}；旧下载仍可能是 {title}_{quality}.{suffix}
                        val videoName = videoFile.name
                        val videoBaseName = videoName?.substringBeforeLast('.')
                        val qualityFromInfo = videoUrls?.keys?.firstOrNull { quality ->
                            videoBaseName != null &&
                                DownloadFileNames.matchesVideoStem(videoCode, quality, videoBaseName)
                        }
                        // 文件名末尾清晰度支持数字+P（如 1080P/2160P）以及 4K/8K。
                        val pattern = """_(\d+P|4K|8K)\.[^.]+$""".toRegex(RegexOption.IGNORE_CASE)
                        val quality = qualityFromInfo
                            ?: pattern.find(videoName.orEmpty())?.groupValues?.get(1)?.uppercase()
                            ?: "unknow"
                        val videoUrl = videoUrls?.get(quality)
                            ?.jsonObject
                            ?.get("link")
                            ?.jsonPrimitive
                            ?.content

                        // 新格式固定叫 thumb.*；旧下载可能是标题命名，找不到再退回任意图片
                        val coverFile = files.firstOrNull { file ->
                            file.isFile &&
                                file.name?.substringBeforeLast('.') == DownloadFileNames.COVER_STEM
                        } ?: files.firstOrNull { file ->
                            file.isFile && file.name?.substringAfterLast('.', "")
                                ?.lowercase() in IMAGE_EXTENSIONS
                        }

                        val videoUri = videoFile.uri.toString()
                        val coverUri = coverFile?.uri?.toString()
                        val videoLength = videoFile.length()
                        val existing = dao.find(videoCode)
                        if (existing != null) {
                            val updated = existing.copy(
                                videoUri = videoUri,
                                coverUri = coverUri,
                                length = existing.length.takeIf { it > 0L } ?: videoLength,
                            )
                            dao.update(updated)
                            LogUtil.d("ImportHanime", "已存在，更新 videoUri/coverUri: $videoCode")
                        } else {
                            val entity = HanimeDownloadEntity(
                                coverUrl = coverUrl,
                                coverUri = coverUri,
                                title = title,
                                addDate = addDate,
                                videoCode = videoCode,
                                videoUri = videoUri,
                                quality = quality,
                                videoUrl = videoUrl.toString(),
                                length = videoLength,
                                downloadedLength = videoLength,
                                state = DownloadState.Finished
                            )
                            dao.insert(entity)
                            LogUtil.d("ImportHanime", "导入完成: $videoCode")
                        }
                    }
                } catch (e: Exception) {
                    LogUtil.e("ImportHanime", "导入失败: $videoCode", e)
                }
            }
    }

    private fun documentSize(context: Context, uri: Uri): Long? =
        try {
            context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    cursor.getLong(0)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }

    /**
     * 检查一个视频文件夹是否有效
     * @param folder 本地 File 文件夹
     * @param updateMetadata 传入一个方法，负责生成元数据
     * @return true 表示有效文件夹
     */
    fun isValidHanimeFolder(
        folder: File,
        updateMetadata: (videoCode: String) -> Unit
    ): Boolean {
        if (!folder.exists() || !folder.isDirectory) return false
        val hasVideo = folder.listFiles()?.any { file ->
            file.isFile && VIDEO_EXTENSIONS.contains(file.extension.lowercase())
        } ?: false

        if (!hasVideo) return false

        val videoCode = folder.name
        updateMetadata(videoCode)
        return true
    }

    /**
     * 升级缺少的元数据文件info.json
     * @param context context
     * @param videoCode 视频id
     * @param uri 视频目录
     * @return true 表示创建成功
     */
    fun updateMetadata(
        context: Context,
        videoCode: String,
        uri: Uri
    ): Boolean {
        //TODO 在做了在做了
        return true
    }

    /**
     * 检查当前设置的自定义目录权限
     * @param context context
     * @return true 表示创建成功
     */
    fun checkSafPermissions(context: Context): Boolean {
        val treeUri = SettingsRepository.safDownloadPath?.toUri() ?: return false
        val docTree = DocumentFile.fromTreeUri(context, treeUri) ?: return false
        return try {
            val testFile = docTree.createFile("text/plain", ".test_permission")
            val result = testFile != null
            testFile?.delete()
            result
        } catch (e: Exception) {
            LogUtil.w("HFileMigrator", "SAF 权限检查失败", e)
            false
        }
    }
    /**
     * 删除某视频目录
     * @param context context
     * @param videoCode videoCode
     * @return
     */
    fun deleteDownloadVideoFolder(context: Context, videoCode: String) {
        if (SettingsRepository.isUsePrivateStorage) {
            // 私有存储模式，使用 File.deleteRecursively
            val folder = File(getAppDownloadFolder(context), "$HANIME_DOWNLOAD_FOLDER/$videoCode")
            if (folder.exists()) folder.deleteRecursively()
        } else {
            // SAF 模式
            val treeUri = SettingsRepository.safDownloadPath?.toUri() ?: return
            val docTree = DocumentFile.fromTreeUri(context, treeUri) ?: return

            val rootDir = docTree.findFile(HANIME_DOWNLOAD_FOLDER) ?: return
            val videoDir = rootDir.findFile(videoCode)
            if (videoDir != null && videoDir.isDirectory) {
                videoDir.delete()
            }
        }
    }
}
