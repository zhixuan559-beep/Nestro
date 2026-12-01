package app.nestro.phone.virtualdisplay.mika

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 第 4 轮第 2 项②后半：胶囊缩略图尺寸（纯函数）；Bitmap 拷贝与像素比对走 instrumented。 */
class VirtualFrameThumbnailTest {

    @Test
    fun portraitFrameScalesToMaxWidthPreservingAspect() {
        // 360×640 的 9:16 帧 → 宽封顶 144，高按比例 256。
        assertEquals(144 to 256, thumbnailSize(360, 640))
    }

    @Test
    fun smallFrameIsNeverUpscaled() {
        assertEquals(100 to 100, thumbnailSize(100, 100))
        assertEquals(144 to 200, thumbnailSize(144, 200))
    }

    @Test
    fun customMaxWidthIsHonored() {
        assertEquals(72 to 128, thumbnailSize(360, 640, maxWidthPx = 72))
    }

    @Test
    fun tinyHeightIsClampedToOnePixel() {
        // 极扁的帧按比例算出的高不足 1px 时钳到 1，不许 0 高建位图。
        assertEquals(144 to 1, thumbnailSize(100_000, 1))
    }

    @Test
    fun illegalSizeReturnsNull() {
        assertNull(thumbnailSize(0, 100))
        assertNull(thumbnailSize(100, 0))
        assertNull(thumbnailSize(-10, 100))
        assertNull(thumbnailSize(100, 100, maxWidthPx = 0))
    }

    @Test
    fun framesDifferNullCases() {
        // 两边都没画面不算变；一边有、一边无须真 Bitmap，走 instrumented 覆盖。
        assertFalse(framesDiffer(null, null))
    }
}
