package app.nestro.phone.virtualdisplay.mika

import android.graphics.Bitmap

/** 胶囊缩略图最长边（px）：10fps 帧流进胶囊前先缩到这个尺寸再拷贝，省内存、省主线程。 */
const val CAPSULE_THUMBNAIL_MAX_WIDTH_PX = 144

/**
 * 等比缩放后的缩略图尺寸：宽封顶，不放大；源尺寸非法时返回 null。
 * 纯函数，可单测。
 */
fun thumbnailSize(
    sourceWidth: Int,
    sourceHeight: Int,
    maxWidthPx: Int = CAPSULE_THUMBNAIL_MAX_WIDTH_PX,
): Pair<Int, Int>? {
    if (sourceWidth <= 0 || sourceHeight <= 0 || maxWidthPx <= 0) return null
    if (sourceWidth <= maxWidthPx) return sourceWidth to sourceHeight
    val height = (sourceHeight.toLong() * maxWidthPx / sourceWidth).toInt().coerceAtLeast(1)
    return maxWidthPx to height
}

/**
 * 把一帧缩成胶囊自有的缩略图拷贝。
 * 必须拷贝、不能直接拿帧流的 Bitmap：MikaAgentDisplay 在下一帧到来 500ms 后就回收
 * 旧预览位图，直接持有会在 ImageView 还画着的时候被回收而崩溃。
 * 返回 null 表示源不可用（已回收/尺寸非法），调用方保持上一张。
 */
fun renderThumbnail(
    source: Bitmap,
    maxWidthPx: Int = CAPSULE_THUMBNAIL_MAX_WIDTH_PX,
): Bitmap? {
    if (source.isRecycled) return null
    val (width, height) = thumbnailSize(source.width, source.height, maxWidthPx) ?: return null
    return runCatching {
        if (width == source.width && height == source.height) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            Bitmap.createScaledBitmap(source, width, height, true)
        }
    }.getOrNull()
}

/**
 * 采样比对两帧像素是否不同：网格采样、容忍每通道 10 的微小抖动；任一为 null 视为不同
 * （有画面↔无画面就是状态变了）；尺寸不同也算不同。
 * 胶囊用它跳过内容没变的重复帧，少做一次 ImageView 重画。
 */
fun framesDiffer(a: Bitmap?, b: Bitmap?): Boolean {
    if (a == null || b == null) return a !== b
    if (a.isRecycled || b.isRecycled) return true
    if (a.width != b.width || a.height != b.height) return true
    val stepX = maxOf(1, a.width / 8)
    val stepY = maxOf(1, a.height / 8)
    var y = 0
    while (y < a.height) {
        var x = 0
        while (x < a.width) {
            val pa = a.getPixel(x, y)
            val pb = b.getPixel(x, y)
            val dr = android.graphics.Color.red(pa) - android.graphics.Color.red(pb)
            val dg = android.graphics.Color.green(pa) - android.graphics.Color.green(pb)
            val db = android.graphics.Color.blue(pa) - android.graphics.Color.blue(pb)
            if (dr * dr + dg * dg + db * db > 10 * 10) return true
            x += stepX
        }
        y += stepY
    }
    return false
}
