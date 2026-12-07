package app.nestro.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import app.nestro.media.MediaProjectStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

enum class GeneratedFileType(val label: String) {
    DOCUMENT("文档"),
    VIDEO("mp4"),
    AUDIO("mp3"),
    HTML("HTML"),
    IMAGE("图片"),
    OTHER("其他")
}

enum class GeneratedFileSource {
    ARTIFACT_STORE,
    MEDIA_ASSET,
    MEDIA_EXPORT,
    GENERATED_DIR
}

data class GeneratedFileItem(
    val id: String,
    val projectId: String,
    val displayName: String,
    val file: File,
    val type: GeneratedFileType,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val source: GeneratedFileSource,
    val artifactRecord: ArtifactRecord? = null,
    val mediaAssetId: String? = null
)

/**
 * 统一读取全部真实落盘的生成文件（不复制文件、不漏类型、外部删文件不崩溃）。
 *
 * 对齐的真实落盘目录：
 * 1) filesDir/artifacts/ （ArtifactStore 文档产物）
 * 2) filesDir/media-editor/<projectId>/assets/ （AI 生成视频/音频、图片与文件素材）
 * 3) filesDir/media-editor/<projectId>/exports/ （时间线导出成品 mp4）
 * 4) filesDir/generated/<projectId>/ 与 filesDir/generated/ （通用生成文件落盘目录）
 */
object GeneratedFilesRepository {
    private val safeProjectPattern = Regex("^[A-Za-z0-9_-]{1,80}$")

    fun storageDirectories(filesDir: File, projectId: String): List<File> {
        val cleanProjectId = projectId.trim().takeIf { safeProjectPattern.matches(it) }
        val dirs = mutableListOf<File>()
        dirs += File(filesDir, "artifacts")
        if (cleanProjectId != null) {
            dirs += File(File(File(filesDir, "media-editor"), cleanProjectId), "assets")
            dirs += File(File(File(filesDir, "media-editor"), cleanProjectId), "exports")
            dirs += File(File(filesDir, "generated"), cleanProjectId)
        }
        dirs += File(filesDir, "generated")
        return dirs
    }

    fun classifyFile(fileName: String, mimeType: String? = null): Pair<GeneratedFileType, String> {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            ext in setOf("mp4", "mov", "mkv", "webm", "m4v") || mime.startsWith("video/") -> {
                val resolvedMime = when (ext) {
                    "mov" -> "video/quicktime"
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    else -> mime.ifBlank { "video/mp4" }
                }
                GeneratedFileType.VIDEO to resolvedMime
            }
            ext in setOf("mp3", "wav", "m4a", "aac", "ogg", "flac") || mime.startsWith("audio/") -> {
                val resolvedMime = when (ext) {
                    "mp3" -> "audio/mpeg"
                    "wav" -> "audio/wav"
                    "m4a" -> "audio/mp4"
                    "aac" -> "audio/aac"
                    "ogg" -> "audio/ogg"
                    "flac" -> "audio/flac"
                    else -> mime.ifBlank { "audio/mpeg" }
                }
                GeneratedFileType.AUDIO to resolvedMime
            }
            ext in setOf("html", "htm") || mime == "text/html" ->
                GeneratedFileType.HTML to "text/html"
            ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic") || mime.startsWith("image/") -> {
                val resolvedMime = when (ext) {
                    "png" -> "image/png"
                    "webp" -> "image/webp"
                    "gif" -> "image/gif"
                    "bmp" -> "image/bmp"
                    "heic" -> "image/heic"
                    else -> mime.ifBlank { "image/jpeg" }
                }
                GeneratedFileType.IMAGE to resolvedMime
            }
            ext in setOf(
                "md", "markdown", "txt", "pdf", "doc", "docx",
                "xls", "xlsx", "ppt", "pptx", "csv", "json", "xml", "log", "rtf"
            ) || mime.startsWith("text/") || mime == "application/pdf" -> {
                val resolvedMime = when (ext) {
                    "pdf" -> "application/pdf"
                    "doc" -> "application/msword"
                    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    "xls" -> "application/vnd.ms-excel"
                    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    "ppt" -> "application/vnd.ms-powerpoint"
                    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                    "md", "markdown" -> "text/markdown"
                    "csv" -> "text/csv"
                    "json" -> "application/json"
                    "xml" -> "application/xml"
                    else -> mime.ifBlank { "text/plain" }
                }
                GeneratedFileType.DOCUMENT to resolvedMime
            }
            else -> GeneratedFileType.OTHER to mime.ifBlank { "application/octet-stream" }
        }
    }

    fun formatFileSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.ROOT, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.ROOT, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun list(context: Context, projectId: String): List<GeneratedFileItem> =
        scan(context.applicationContext.filesDir, projectId)

    /**
     * 扫描全部真实落盘目录并按修改/创建时间倒序返回；
     * 索引缺失、索引损坏或文件已被外部删除时均不崩溃、自动跳过不存在文件。
     */
    fun scan(filesDir: File, projectId: String): List<GeneratedFileItem> {
        val cleanProjectId = projectId.trim().takeIf { safeProjectPattern.matches(it) } ?: return emptyList()
        val seenPaths = HashSet<String>()
        val collected = mutableListOf<GeneratedFileItem>()

        fun addItem(item: GeneratedFileItem) {
            if (!item.file.isFile) return
            val canonical = runCatching { item.file.canonicalPath }.getOrDefault(item.file.absolutePath)
            if (seenPaths.add(canonical)) {
                collected += item
            }
        }

        // 1) ArtifactStore: filesDir/artifacts/
        val artifactsDir = File(filesDir, "artifacts")
        val artifactForeignFiles = HashSet<String>()
        val artifactIndexedFiles = HashSet<String>()
        val indexFile = File(artifactsDir, "index.json")
        if (indexFile.isFile) {
            runCatching {
                val rows = JSONArray(indexFile.readText(Charsets.UTF_8))
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    val id = row.optString("id")
                    val rowProjectId = row.optString("projectId")
                    val title = row.optString("title")
                    val fileName = row.optString("fileName")
                    if (id.isBlank() || fileName.isBlank()) continue
                    artifactIndexedFiles += fileName
                    if (rowProjectId != cleanProjectId) {
                        artifactForeignFiles += fileName
                        continue
                    }
                    val target = File(artifactsDir, fileName)
                    if (!target.isFile) continue // 外部已删：自动消失，不崩
                    val version = row.optInt("version", 1).coerceAtLeast(1)
                    val createdAt = row.optLong("createdAt", 0L).let { if (it > 0L) it else target.lastModified() }
                    val displayName = artifactDisplayName(title, fileName, version)
                    val record = ArtifactRecord(
                        id = id,
                        projectId = rowProjectId,
                        title = title,
                        fileName = fileName,
                        mimeType = row.optString("mimeType", "text/markdown"),
                        createdAt = createdAt,
                        sizeBytes = target.length(),
                        version = version
                    )
                    val (type, mime) = classifyFile(displayName, record.mimeType)
                    addItem(
                        GeneratedFileItem(
                            id = "artifact:$id",
                            projectId = cleanProjectId,
                            displayName = displayName,
                            file = target,
                            type = type,
                            mimeType = mime,
                            sizeBytes = target.length(),
                            modifiedAt = createdAt,
                            source = GeneratedFileSource.ARTIFACT_STORE,
                            artifactRecord = record
                        )
                    )
                }
            }
        }
        if (artifactsDir.isDirectory) {
            artifactsDir.listFiles().orEmpty().forEach { file ->
                if (!file.isFile || file.name == "index.json" || file.name.startsWith(".")) return@forEach
                if (file.name in artifactIndexedFiles || file.name in artifactForeignFiles) return@forEach
                // 未登记到 index.json 的直接落盘文件（仅当不属于其他项目时展示）
                val (type, mime) = classifyFile(file.name)
                addItem(
                    GeneratedFileItem(
                        id = "artifact-file:${file.name}",
                        projectId = cleanProjectId,
                        displayName = file.name,
                        file = file,
                        type = type,
                        mimeType = mime,
                        sizeBytes = file.length(),
                        modifiedAt = file.lastModified(),
                        source = GeneratedFileSource.GENERATED_DIR
                    )
                )
            }
        }

        // 2) MediaProjectStore assets & exports: filesDir/media-editor/<projectId>/
        val mediaProjectDir = File(File(filesDir, "media-editor"), cleanProjectId)
        val assetsDir = File(mediaProjectDir, "assets")
        val mediaManifestFile = File(mediaProjectDir, "project.json")
        val indexedMediaFiles = HashSet<String>()
        if (mediaManifestFile.isFile) {
            runCatching {
                val manifest = JSONObject(mediaManifestFile.readText(Charsets.UTF_8))
                val assets = manifest.optJSONArray("assets") ?: JSONArray()
                for (i in 0 until assets.length()) {
                    val row = assets.optJSONObject(i) ?: continue
                    val assetId = row.optString("id")
                    val fileName = row.optString("fileName")
                    val displayName = row.optString("displayName").ifBlank { fileName }
                    val mimeRaw = row.optString("mimeType")
                    val importedAt = row.optLong("importedAt", 0L)
                    if (assetId.isBlank() || fileName.isBlank()) continue
                    indexedMediaFiles += fileName
                    val target = File(assetsDir, fileName)
                    if (!target.isFile) continue // 外部已删：自动消失，不崩
                    val (type, mime) = classifyFile(displayName.ifBlank { fileName }, mimeRaw)
                    val modifiedAt = if (importedAt > 0L) importedAt else target.lastModified()
                    addItem(
                        GeneratedFileItem(
                            id = "media-asset:$assetId",
                            projectId = cleanProjectId,
                            displayName = displayName,
                            file = target,
                            type = type,
                            mimeType = mime,
                            sizeBytes = target.length(),
                            modifiedAt = modifiedAt,
                            source = GeneratedFileSource.MEDIA_ASSET,
                            mediaAssetId = assetId
                        )
                    )
                }
            }
        }
        if (assetsDir.isDirectory) {
            assetsDir.listFiles().orEmpty().forEach { file ->
                if (!file.isFile || file.name.startsWith(".") || file.name in indexedMediaFiles) return@forEach
                val (type, mime) = classifyFile(file.name)
                addItem(
                    GeneratedFileItem(
                        id = "media-asset-raw:${file.name}",
                        projectId = cleanProjectId,
                        displayName = file.name,
                        file = file,
                        type = type,
                        mimeType = mime,
                        sizeBytes = file.length(),
                        modifiedAt = file.lastModified(),
                        source = GeneratedFileSource.MEDIA_ASSET
                    )
                )
            }
        }

        val exportsDir = File(mediaProjectDir, "exports")
        if (exportsDir.isDirectory) {
            exportsDir.listFiles().orEmpty().forEach { file ->
                if (!file.isFile || file.name.startsWith(".") || file.length() <= 0L) return@forEach
                val (type, mime) = classifyFile(file.name)
                addItem(
                    GeneratedFileItem(
                        id = "media-export:${file.name}",
                        projectId = cleanProjectId,
                        displayName = file.name,
                        file = file,
                        type = type,
                        mimeType = mime,
                        sizeBytes = file.length(),
                        modifiedAt = file.lastModified(),
                        source = GeneratedFileSource.MEDIA_EXPORT
                    )
                )
            }
        }

        // 3) Generic generated dir: filesDir/generated/<projectId>/ and filesDir/generated/
        val projectGeneratedDir = File(File(filesDir, "generated"), cleanProjectId)
        val rootGeneratedDir = File(filesDir, "generated")
        listOf(projectGeneratedDir, rootGeneratedDir).forEach { dir ->
            if (!dir.isDirectory) return@forEach
            dir.listFiles().orEmpty().forEach { file ->
                if (!file.isFile || file.name.startsWith(".")) return@forEach
                val (type, mime) = classifyFile(file.name)
                addItem(
                    GeneratedFileItem(
                        id = "generated:${file.name}",
                        projectId = cleanProjectId,
                        displayName = file.name,
                        file = file,
                        type = type,
                        mimeType = mime,
                        sizeBytes = file.length(),
                        modifiedAt = file.lastModified(),
                        source = GeneratedFileSource.GENERATED_DIR
                    )
                )
            }
        }

        return collected.sortedWith(
            compareByDescending<GeneratedFileItem> { it.modifiedAt }
                .thenBy { it.displayName.lowercase(Locale.ROOT) }
        )
    }

    fun contentUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun delete(context: Context, item: GeneratedFileItem): Boolean {
        return when (item.source) {
            GeneratedFileSource.ARTIFACT_STORE -> {
                val record = item.artifactRecord
                if (record != null) {
                    ArtifactStore.delete(context, record)
                    true
                } else {
                    !item.file.exists() || item.file.delete()
                }
            }
            GeneratedFileSource.MEDIA_ASSET -> {
                val assetId = item.mediaAssetId
                if (assetId != null) {
                    MediaProjectStore.deleteAsset(context, item.projectId, assetId)
                    true
                } else {
                    !item.file.exists() || item.file.delete()
                }
            }
            GeneratedFileSource.MEDIA_EXPORT,
            GeneratedFileSource.GENERATED_DIR -> !item.file.exists() || item.file.delete()
        }
    }

    private fun artifactDisplayName(title: String, fileName: String, version: Int): String {
        val cleanTitle = title.trim().ifBlank { fileName }
        val ext = fileName.substringAfterLast('.', "md")
        val hasKnownExt = '.' in cleanTitle && cleanTitle.substringAfterLast('.').length in 1..6
        val base = if (hasKnownExt) cleanTitle else "$cleanTitle.$ext"
        return if (version > 1) {
            val stem = base.substringBeforeLast('.')
            val suffix = base.substringAfterLast('.', "")
            if (suffix.isNotEmpty()) "$stem (v$version).$suffix" else "$base (v$version)"
        } else base
    }
}
