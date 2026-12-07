package app.nestro.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * 项9 文件页数据源纯逻辑断言（JVM 单测）：
 * - 路径对齐（artifacts、media-editor/<projectId>/assets、media-editor/<projectId>/exports、generated）
 * - 类型分类（文档/mp4/mp3/HTML/图片/其他）
 * - 按时间倒序排列
 * - 外部删文件后不崩溃且自动消失
 */
class GeneratedFilesRepositoryTest {

    @Test
    fun storageDirectoriesAlignAllRealGeneratedPaths() {
        val root = Files.createTempDirectory("nestro-dirs-").toFile()
        try {
            val dirs = GeneratedFilesRepository.storageDirectories(root, "proj-1")
            assertEquals(
                listOf(
                    File(root, "artifacts"),
                    File(root, "media-editor/proj-1/assets"),
                    File(root, "media-editor/proj-1/exports"),
                    File(root, "generated/proj-1"),
                    File(root, "generated")
                ),
                dirs
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun classifiesAllSupportedFileTypesAccurately() {
        assertEquals(GeneratedFileType.DOCUMENT, GeneratedFilesRepository.classifyFile("周报.md").first)
        assertEquals(GeneratedFileType.DOCUMENT, GeneratedFilesRepository.classifyFile("合同.pdf").first)
        assertEquals(GeneratedFileType.VIDEO, GeneratedFilesRepository.classifyFile("demo.mp4").first)
        assertEquals(GeneratedFileType.AUDIO, GeneratedFilesRepository.classifyFile("voice.mp3").first)
        assertEquals(GeneratedFileType.AUDIO, GeneratedFilesRepository.classifyFile("voice.wav").first)
        assertEquals(GeneratedFileType.HTML, GeneratedFilesRepository.classifyFile("page.html").first)
        assertEquals(GeneratedFileType.IMAGE, GeneratedFilesRepository.classifyFile("pic.png").first)
        assertEquals(GeneratedFileType.OTHER, GeneratedFilesRepository.classifyFile("archive.bin").first)
    }

    @Test
    fun scansAllGeneratedLocationsSortedNewestFirstAndIgnoresExternallyDeletedFiles() {
        val filesDir = Files.createTempDirectory("nestro-files-scan-").toFile()
        try {
            val projectId = "proj-a"

            // 1) ArtifactStore 文档 + 另一项目的隔离文档
            val artifactsDir = File(filesDir, "artifacts").apply { mkdirs() }
            val docId = UUID.randomUUID().toString()
            val otherDocId = UUID.randomUUID().toString()
            File(artifactsDir, "$docId.md").writeText("# 项目周报")
            File(artifactsDir, "$otherDocId.md").writeText("# 其他项目")
            val indexRows = JSONArray()
                .put(
                    JSONObject()
                        .put("id", docId)
                        .put("projectId", projectId)
                        .put("title", "项目周报")
                        .put("fileName", "$docId.md")
                        .put("mimeType", "text/markdown")
                        .put("createdAt", 1_000L)
                        .put("sizeBytes", 13L)
                        .put("version", 1)
                )
                .put(
                    JSONObject()
                        .put("id", otherDocId)
                        .put("projectId", "proj-other")
                        .put("title", "其他项目")
                        .put("fileName", "$otherDocId.md")
                        .put("mimeType", "text/markdown")
                        .put("createdAt", 9_000L)
                        .put("sizeBytes", 13L)
                        .put("version", 1)
                )
            File(artifactsDir, "index.json").writeText(indexRows.toString())

            // 2) MediaProjectStore assets (mp4 / mp3 / png / html)
            val mediaDir = File(filesDir, "media-editor/$projectId").apply { mkdirs() }
            val assetsDir = File(mediaDir, "assets").apply { mkdirs() }
            val videoId = UUID.randomUUID().toString()
            val audioId = UUID.randomUUID().toString()
            val imageId = UUID.randomUUID().toString()
            val htmlId = UUID.randomUUID().toString()
            File(assetsDir, "$videoId.mp4").writeBytes(byteArrayOf(1, 2, 3, 4))
            File(assetsDir, "$audioId.mp3").writeBytes(byteArrayOf(5, 6, 7))
            File(assetsDir, "$imageId.png").writeBytes(byteArrayOf(8, 9))
            File(assetsDir, "$htmlId.html").writeText("<html><body>hi</body></html>")
            val assetsArray = JSONArray()
                .put(JSONObject().put("id", videoId).put("projectId", projectId).put("fileName", "$videoId.mp4").put("displayName", "生成视频.mp4").put("mimeType", "video/mp4").put("kind", "VIDEO").put("byteSize", 4L).put("durationMs", 1000L).put("sha256", "a").put("importedAt", 2_000L))
                .put(JSONObject().put("id", audioId).put("projectId", projectId).put("fileName", "$audioId.mp3").put("displayName", "配音.mp3").put("mimeType", "audio/mpeg").put("kind", "AUDIO").put("byteSize", 3L).put("durationMs", 1000L).put("sha256", "b").put("importedAt", 3_000L))
                .put(JSONObject().put("id", imageId).put("projectId", projectId).put("fileName", "$imageId.png").put("displayName", "封面图.png").put("mimeType", "image/png").put("kind", "IMAGE").put("byteSize", 2L).put("durationMs", 5000L).put("sha256", "c").put("importedAt", 4_000L))
                .put(JSONObject().put("id", htmlId).put("projectId", projectId).put("fileName", "$htmlId.html").put("displayName", "简报.html").put("mimeType", "text/html").put("kind", "FILE").put("byteSize", 26L).put("durationMs", 0L).put("sha256", "d").put("importedAt", 5_000L))
            File(mediaDir, "project.json").writeText(
                JSONObject().put("schemaVersion", 1).put("projectId", projectId).put("assets", assetsArray).toString()
            )

            // 3) MediaProjectStore exports (mp4)
            val exportsDir = File(mediaDir, "exports").apply { mkdirs() }
            val exportFile = File(exportsDir, "export-1234.mp4").apply {
                writeBytes(byteArrayOf(10, 11, 12))
                setLastModified(6_000L)
            }

            val items = GeneratedFilesRepository.scan(filesDir, projectId)
            assertEquals(6, items.size)
            // 按时间倒序（最新在前）且不包含其他项目文件
            assertEquals(
                listOf("export-1234.mp4", "简报.html", "封面图.png", "配音.mp3", "生成视频.mp4", "项目周报.md"),
                items.map { it.displayName }
            )
            assertEquals(
                listOf(
                    GeneratedFileType.VIDEO,
                    GeneratedFileType.HTML,
                    GeneratedFileType.IMAGE,
                    GeneratedFileType.AUDIO,
                    GeneratedFileType.VIDEO,
                    GeneratedFileType.DOCUMENT
                ),
                items.map { it.type }
            )

            // 外部删除两个文件：列表不崩且自动消失
            assertTrue(File(assetsDir, "$audioId.mp3").delete())
            assertTrue(exportFile.delete())

            val afterExternalDelete = GeneratedFilesRepository.scan(filesDir, projectId)
            assertEquals(
                listOf("简报.html", "封面图.png", "生成视频.mp4", "项目周报.md"),
                afterExternalDelete.map { it.displayName }
            )
        } finally {
            filesDir.deleteRecursively()
        }
    }
}
