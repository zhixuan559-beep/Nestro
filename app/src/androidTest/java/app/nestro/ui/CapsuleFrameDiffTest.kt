package app.nestro.ui

import android.graphics.Bitmap
import android.graphics.Color
import app.nestro.phone.virtualdisplay.mika.framesDiffer
import app.nestro.phone.virtualdisplay.mika.renderThumbnail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第 4 轮第 2 项②后半：胶囊接 10fps 帧流——验收证据是像素级的帧差，
 * 不是只看代码接了流。
 *
 * 两张纯色帧（红→蓝）模拟虚拟屏画面随操作变化：缩略图必须跟着变；
 * 拷贝语义是关键安全点：MikaAgentDisplay 在下一帧到来 500ms 后就回收旧预览位图，
 * 胶囊直接持有源位图会在画着的时候被回收而崩溃，所以缩略图必须是自有拷贝，
 * 源回收后仍能正常读像素。
 */
class CapsuleFrameDiffTest {

    private fun solidFrame(color: Int, width: Int = 360, height: Int = 640): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test
    fun differentFramesProduceDifferentThumbnails() {
        val red = solidFrame(Color.RED)
        val blue = solidFrame(Color.BLUE)
        val thumbRed = renderThumbnail(red)
        val thumbBlue = renderThumbnail(blue)
        assertTrue("红帧与蓝帧的缩略图内容应不同", thumbRed != null && thumbBlue != null)
        assertTrue("红帧与蓝帧的缩略图像素应不同", framesDiffer(thumbRed, thumbBlue))
        assertEquals(Color.RED, thumbRed!!.getPixel(10, 10))
        assertEquals(Color.BLUE, thumbBlue!!.getPixel(10, 10))
    }

    @Test
    fun identicalFramesDoNotDiffer() {
        val frame = solidFrame(Color.GREEN)
        val first = renderThumbnail(frame)
        val second = renderThumbnail(frame)
        assertFalse("同一帧两次渲染的缩略图应判定为相同，胶囊不该重复画", framesDiffer(first, second))
    }

    @Test
    fun thumbnailIsAnOwnedCopyThatSurvivesSourceRecycle() {
        val frame = solidFrame(Color.RED)
        val thumb = renderThumbnail(frame)
        assertTrue(thumb != null)
        assertNotSame("缩略图必须是拷贝，不能直接持有帧流的位图", frame, thumb)
        frame.recycle()
        // 源已被显示层回收：缩略图仍是有效位图，读像素不抛、不崩。
        assertFalse(thumb!!.isRecycled)
        assertEquals(Color.RED, thumb.getPixel(10, 10))
    }

    @Test
    fun oneSidedNullCountsAsChange() {
        val frame = solidFrame(Color.RED)
        val thumb = renderThumbnail(frame)
        assertTrue(framesDiffer(thumb, null))
        assertTrue(framesDiffer(null, thumb))
    }

    @Test
    fun recycledSourceRendersNullWithoutCrash() {
        val frame = solidFrame(Color.RED)
        frame.recycle()
        assertNull(renderThumbnail(frame))
    }
}
