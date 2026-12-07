package app.nestro.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.nestro.data.GeneratedFileItem
import app.nestro.data.GeneratedFileType
import app.nestro.data.GeneratedFilesRepository
import app.nestro.ui.theme.NestroTypeScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun iconForFileType(type: GeneratedFileType): ImageVector = when (type) {
    GeneratedFileType.DOCUMENT -> Icons.Outlined.Description
    GeneratedFileType.VIDEO -> Icons.Outlined.Movie
    GeneratedFileType.AUDIO -> Icons.Outlined.AudioFile
    GeneratedFileType.HTML -> Icons.Outlined.Code
    GeneratedFileType.IMAGE -> Icons.Outlined.Image
    GeneratedFileType.OTHER -> Icons.Outlined.Folder
}

private fun decodeThumbnail(file: File, targetPx: Int = 144): ImageBitmap? {
    if (!file.isFile) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > targetPx * 2 || bounds.outHeight / sample > targetPx * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
    }.getOrNull()
}

private fun openGeneratedFile(context: Context, item: GeneratedFileItem): String? {
    if (!item.file.isFile) return null
    return runCatching {
        val uri = GeneratedFilesRepository.contentUri(context, item.file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, item.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        null
    }.getOrElse { error ->
        when (error) {
            is ActivityNotFoundException -> "当前设备没有可打开此类文件的应用"
            else -> error.message ?: "无法打开此文件"
        }
    }
}

private fun shareGeneratedFile(context: Context, item: GeneratedFileItem): String? {
    if (!item.file.isFile) return null
    return runCatching {
        val uri = GeneratedFilesRepository.contentUri(context, item.file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(item.mimeType)
            .putExtra(Intent.EXTRA_SUBJECT, item.displayName)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply {
                clipData = ClipData.newRawUri(item.displayName, uri)
            }
        val chooser = Intent.createChooser(send, "分享文件")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is android.app.Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        null
    }.getOrElse { error ->
        error.message ?: "当前设备无法打开分享面板"
    }
}

@Composable
fun ArtifactLibraryPage(projectId: String, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(emptyList<GeneratedFileItem>()) }
    var loaded by remember { mutableStateOf(false) }
    var errorStatus by remember { mutableStateOf("") }
    var selectedForDelete by remember { mutableStateOf<GeneratedFileItem?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh++
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(projectId) {
        errorStatus = ""
        selectedForDelete = null
    }

    LaunchedEffect(projectId, refresh) {
        val result = withContext(Dispatchers.IO) {
            runCatching { GeneratedFilesRepository.list(context, projectId) }
        }
        withContext(Dispatchers.Main.immediate) {
            loaded = true
            result.onSuccess { list ->
                files = list
            }.onFailure { error ->
                errorStatus = error.message ?: "文件列表读取失败"
            }
        }
    }

    SettingsPageScaffold(
        title = "生成的文件",
        subtitle = if (files.isNotEmpty()) "${files.size} 个文件" else null,
        scrollKey = "artifacts",
        contentReady = loaded,
        onBack = onBack
    ) {

        if (errorStatus.isNotBlank()) {
            Text(errorStatus, color = ColorStop, style = NestroTypeScale.secondary)
        }

        if (loaded && files.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("还没有生成的文件", color = Muted, style = NestroTypeScale.body)
            }
        } else if (files.isNotEmpty()) {
            Surface(
                color = Card,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth()) {
                    files.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(color = Line, modifier = Modifier.padding(horizontal = 14.dp))
                        }
                        GeneratedFileRow(
                            item = item,
                            onOpen = {
                                if (!item.file.isFile) {
                                    refresh++
                                } else {
                                    errorStatus = openGeneratedFile(context, item).orEmpty()
                                }
                            },
                            onShare = {
                                if (!item.file.isFile) {
                                    refresh++
                                } else {
                                    errorStatus = shareGeneratedFile(context, item).orEmpty()
                                }
                            },
                            onRequestDelete = {
                                if (!item.file.isFile) {
                                    refresh++
                                } else {
                                    selectedForDelete = item
                                }
                            }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    selectedForDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { selectedForDelete = null },
            title = { Text("删除文件？") },
            text = { Text("将删除「${item.displayName}」。此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    selectedForDelete = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { GeneratedFilesRepository.delete(context, item) }
                        }
                        withContext(Dispatchers.Main.immediate) {
                            result.onSuccess {
                                errorStatus = ""
                                refresh++
                            }.onFailure { error ->
                                errorStatus = error.message ?: "删除失败"
                                refresh++
                            }
                        }
                    }
                }) { Text("确认删除", color = ColorStop) }
            },
            dismissButton = {
                TextButton(onClick = { selectedForDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun GeneratedFileRow(
    item: GeneratedFileItem,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var thumbnail by remember(item.id, item.modifiedAt) { mutableStateOf<ImageBitmap?>(null) }
    if (item.type == GeneratedFileType.IMAGE) {
        LaunchedEffect(item.id, item.modifiedAt) {
            thumbnail = withContext(Dispatchers.IO) { decodeThumbnail(item.file) }
        }
    }
    val dateText = remember(item.modifiedAt) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(item.modifiedAt))
    }
    val sizeText = remember(item.sizeBytes) {
        GeneratedFilesRepository.formatFileSize(item.sizeBytes)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = Card2,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.size(44.dp)
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val bmp = thumbnail
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                    )
                } else {
                    Icon(
                        imageVector = iconForFileType(item.type),
                        contentDescription = item.type.label,
                        tint = Ink,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = item.displayName,
                color = Ink,
                style = NestroTypeScale.rowTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${item.type.label} · $dateText · $sizeText",
                color = Muted,
                style = NestroTypeScale.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Outlined.Share,
                contentDescription = "分享 ${item.displayName}",
                tint = Ink,
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(onClick = onRequestDelete, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = "删除 ${item.displayName}",
                tint = ColorStop,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}
