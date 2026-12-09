package app.nestro.phone.virtualdisplay.mika

import org.junit.Assert.assertEquals
import org.junit.Test

class Round18FramePathTest {

    @Test
    fun stridedFrameBytesIncludesRowPadding() {
        // 540 宽带填充到 544：整帧字节按填充宽算，短缓冲垫到这个长度。
        assertEquals(544 * 960 * 4, stridedFrameBytes(544, 960))
        assertEquals(540 * 960 * 4, stridedFrameBytes(540, 960))
    }
}
