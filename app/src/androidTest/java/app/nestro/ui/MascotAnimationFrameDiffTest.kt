package app.nestro.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 第三轮第 1 项：吉祥物真机不动——验收证据必须是间隔截图的帧差，不许只看代码在。
 * 两帧之间真实等待（不用测试时钟快进），在模拟器上证明画面真的在变。
 * 根因（2026-11-30 查清）：动画一直在跑，但常态只有 3% 呼吸缩放（56dp 头像上约 1.7dp）
 * 加 270ms 眨眼，真机上肉眼不可见；上一轮 CI 只验了眨眼/嘴动的纯函数数学，从未验过真动。
 */
class MascotAnimationFrameDiffTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun idleAvatarChangesPixelsOverRealTime() {
        composeRule.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MascotAvatar(
                    mascot = "capybara",
                    avatar = "✦",
                    name = "小轩",
                    size = 320.dp,
                    state = MascotState.Idle,
                )
            }
        }
        composeRule.waitForIdle()
        val first = composeRule.onRoot().captureToImage().asAndroidBitmap()
        // 呼吸周期 2.4 秒：900ms 内缩放与浮动都走到约一半，帧差必须肉眼级。
        Thread.sleep(900)
        val second = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val diff = centerDifferingPixelFraction(first, second)
        assertTrue("常态吉祥物 900ms 内画面应有可见变化，中心区帧差=$diff", diff > 0.005f)
    }

    @Test
    fun speakingAvatarMouthMovesOverRealTime() {
        composeRule.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MascotAvatar(
                    mascot = "capybara",
                    avatar = "✦",
                    name = "小轩",
                    size = 320.dp,
                    state = MascotState.Speaking,
                )
            }
        }
        composeRule.waitForIdle()
        val first = composeRule.onRoot().captureToImage().asAndroidBitmap()
        // 嘴动周期约 260ms：140ms 约半个周期，嘴从张到合，帧差必须肉眼级。
        Thread.sleep(140)
        val second = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val diff = centerDifferingPixelFraction(first, second)
        assertTrue("说话态吉祥物 140ms 内嘴部应有可见变化，中心区帧差=$diff", diff > 0.005f)
    }

    /**
     * 只比中心方形区（吉祥物所在处）：整屏比会把头像外的空白底也算进分母，
     * 帧差被稀释到阈值附近；中心区只含头像，呼吸/嘴动的像素变化占得住。
     */
    private fun centerDifferingPixelFraction(a: Bitmap, b: Bitmap): Float {
        val sidePx = with(composeRule.density) { 320.dp.toPx().toInt() }
        val w = minOf(a.width, b.width)
        val h = minOf(a.height, b.height)
        val side = minOf(sidePx, w, h)
        val left = (w - side) / 2
        val top = (h - side) / 2
        var differing = 0
        var total = 0
        var x = left
        while (x < left + side) {
            var y = top
            while (y < top + side) {
                val pa = a.getPixel(x, y)
                val pb = b.getPixel(x, y)
                val dr = android.graphics.Color.red(pa) - android.graphics.Color.red(pb)
                val dg = android.graphics.Color.green(pa) - android.graphics.Color.green(pb)
                val db = android.graphics.Color.blue(pa) - android.graphics.Color.blue(pb)
                if (dr * dr + dg * dg + db * db > 10 * 10) differing++
                total++
                y += 2
            }
            x += 2
        }
        return if (total == 0) 0f else differing.toFloat() / total
    }
}
