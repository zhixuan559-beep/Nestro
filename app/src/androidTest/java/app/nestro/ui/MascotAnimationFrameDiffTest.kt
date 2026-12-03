package app.nestro.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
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
 * 时间必须用测试时钟走（mainClock.advanceTimeBy）：吉祥物动画走
 * rememberInfiniteTransition，跑在 Compose 测试时钟上；Thread.sleep 只睡
 * 真实时间，测试时钟原地不动，两次截图是同一帧、帧差恒为 0.0——#1871
 * 两用例正是这么失败的（帧差=0.0），不是产品不动，是测试没把时间推过去。
 * advanceTimeBy 按 16ms 步进泵帧，推 900ms 后画出的那帧与真实时间 900ms
 * 后画出的那帧是同一个动画值，帧差证据照样成立。
 * 根因（2026-11-30 查清）：动画一直在跑，但常态只有 3% 呼吸缩放（56dp 头像上约 1.7dp）
 * 加 270ms 眨眼，真机上肉眼不可见；上一轮 CI 只验了眨眼/嘴动的纯函数数学，从未验过真动。
 */
class MascotAnimationFrameDiffTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun idleAvatarChangesPixelsOverRealTime() {
        composeRule.mainClock.autoAdvance = false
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
        composeRule.mainClock.advanceTimeBy(900)
        composeRule.waitForIdle()
        val second = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val diff = centerDifferingPixelFraction(first, second)
        assertTrue("常态吉祥物 900ms 内画面应有可见变化，中心区帧差=$diff", diff > 0.005f)
    }

    @Test
    fun speakingAvatarMouthMovesOverRealTime() {
        composeRule.mainClock.autoAdvance = false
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
        composeRule.mainClock.advanceTimeBy(140)
        composeRule.waitForIdle()
        val second = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val diff = centerDifferingPixelFraction(first, second)
        assertTrue("说话态吉祥物 140ms 内嘴部应有可见变化，中心区帧差=$diff", diff > 0.005f)
    }

    /**
     * 第五轮第 8 项：卡皮巴拉动作去僵硬——验收不看静帧，看连续帧。
     * 干活态敲键盘是 170ms 快敲＋260ms 慢敲两路起伏叠加，60ms 一采样连采 6 帧：
     * 全程总变化要肉眼级（动了），且没有任何一步扛下全程的大头（没跳变）——
     * 哪一步的帧差 ≈ 全程总帧差，就是一帧硬切，弹簧/缓动/次级动作等于没起作用。
     * 阈值全是相对量（最大步进 < 总变化的 80%），不依赖绝对像素数。
     */
    @Test
    fun workingAvatarTypingMotionIsContinuousNotJumping() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MascotAvatar(
                    mascot = "capybara",
                    avatar = "✦",
                    name = "小轩",
                    size = 320.dp,
                    state = MascotState.Working,
                )
            }
        }
        composeRule.waitForIdle()
        val frames = mutableListOf(captureFrame())
        repeat(5) {
            composeRule.mainClock.advanceTimeBy(60)
            frames += captureFrame()
        }
        val total = centerDifferingPixelFraction(frames.first(), frames.last())
        assertTrue("干活态 300ms 内画面应有可见变化，总帧差=$total", total > 0.005f)
        val steps = consecutiveDiffs(frames)
        assertTrue("干活态细粒度采样里至少一步画面在动，步进=$steps", steps.any { it > 0f })
        val maxStep = steps.maxOrNull() ?: 0f
        assertTrue("干活态动作应连续渐变、不许一帧硬切，最大步进=$maxStep，总帧差=$total", maxStep < 0.8f * total)
    }

    /**
     * 第五轮第 8 项：状态切换 Crossfade 300ms＋弹簧倾斜——从常态切到聆听，
     * 姿态图淡入淡出、倾斜弹簧回稳，100ms 一采样连采 5 帧：
     * 100ms 时只换了一部分（帧差 < 终态帧差），且没有任何一步扛下全程的大头。
     * 直接换图会是第一步帧差 ≈ 全程总帧差，本用例会红。
     */
    @Test
    fun listeningPoseCrossfadeIsGradualNotASwap() {
        composeRule.mainClock.autoAdvance = false
        val state = mutableStateOf(MascotState.Idle)
        composeRule.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MascotAvatar(
                    mascot = "capybara",
                    avatar = "✦",
                    name = "小轩",
                    size = 320.dp,
                    state = state.value,
                )
            }
        }
        composeRule.waitForIdle()
        val before = captureFrame()
        composeRule.runOnIdle { state.value = MascotState.Listening }
        val frames = mutableListOf<Bitmap>()
        repeat(4) {
            composeRule.mainClock.advanceTimeBy(100)
            frames += captureFrame()
        }
        val total = centerDifferingPixelFraction(before, frames.last())
        assertTrue("切到聆听态后姿态应真的换了，总帧差=$total", total > 0.005f)
        val early = centerDifferingPixelFraction(before, frames.first())
        assertTrue("Crossfade 应渐变：100ms 时只换了一部分，早期帧差=$early，总帧差=$total", early < total)
        val steps = consecutiveDiffs(listOf(before) + frames)
        val maxStep = steps.maxOrNull() ?: 0f
        assertTrue("状态切换应连续渐变、不许一帧硬切，最大步进=$maxStep，总帧差=$total", maxStep < 0.8f * total)
    }

    private fun captureFrame(): Bitmap {
        composeRule.waitForIdle()
        return composeRule.onRoot().captureToImage().asAndroidBitmap()
    }

    private fun consecutiveDiffs(frames: List<Bitmap>): List<Float> =
        frames.zipWithNext { a, b -> centerDifferingPixelFraction(a, b) }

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
