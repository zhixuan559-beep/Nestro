package app.nestro.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.test.platform.app.InstrumentationRegistry
import app.nestro.R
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

    /**
     * 第九轮第 3 项：常态待机静止不动——验收是连续帧核对，不是看代码。
     * 采样覆盖一个完整眨眼周期（3.4s）加呼吸周期（2.4s）：900ms 一采连采 5 帧，
     * 每一步帧差都必须严格为 0（待机态不读无限过渡的值，组合不重组，画面逐帧相同）。
     * 与第三轮旧断言（待机 900ms 内帧差 > 0.005）正面冲突，旧断言随本轮规则作废。
     */
    @Test
    fun idleAvatarStaysStillOverRealTime() {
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
        val frames = mutableListOf(captureFrame())
        repeat(4) {
            composeRule.mainClock.advanceTimeBy(900)
            frames += captureFrame()
        }
        val steps = consecutiveDiffs(frames)
        assertTrue("待机态 3.6s 内画面应完全静止，步进帧差=$steps", steps.all { it == 0f })
    }

    /**
     * 第九轮第 3 项：卡皮巴拉眼睛改回黑色（深色），不许黄眼。
     * 三张 webp 的虹膜环已由棕黄改成近黑（只改虹膜环，瞳孔/高光/巩膜不动）；
     * 本用例按实测量出的虹膜椭圆逐眼核对：环内（除瞳孔）棕黄色像素占比 < 0.12。
     * 原图该值 0.24–0.70，改后 0.02–0.08，阈值取中间，两边都有余量。
     * 椭圆参数与改图脚本（recolor6.py）同源：中心/半轴/瞳孔中心/瞳孔半径均为
     * 1600×1600 原图上的实测值，drawable-nodpi 不缩放，可直接用像素坐标。
     */
    @Test
    fun mascotEyesAreDarkNotAmber() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cases = listOf(
            R.drawable.mascot_capybara to listOf(
                EyeEllipse(620, 391, 41, 48, 619, 400, 24),
                EyeEllipse(970, 367, 40, 44, 968, 366, 22),
            ),
            R.drawable.mascot_capybara_listen to listOf(
                EyeEllipse(670, 388, 45, 48, 668, 388, 20),
                EyeEllipse(975, 262, 20, 18, 975, 262, 8),
            ),
            R.drawable.mascot_capybara_work to listOf(
                EyeEllipse(810, 550, 45, 46, 807, 551, 25),
                EyeEllipse(464, 561, 12, 22, 464, 561, 6),
            ),
        )
        for ((res, eyes) in cases) {
            val bitmap = BitmapFactory.decodeResource(
                context.resources,
                res,
                BitmapFactory.Options().apply { inScaled = false },
            ) ?: error("解不出 drawable $res")
            for (eye in eyes) {
                val amberFraction = amberFractionInIrisRing(bitmap, eye)
                assertTrue(
                    "眼睛应为深色：drawable=$res 虹膜环棕黄占比=$amberFraction（应 < 0.12）",
                    amberFraction < 0.12f,
                )
            }
            bitmap.recycle()
        }
    }

    /** 虹膜椭圆：中心/半轴＋瞳孔中心/半径（1600×1600 原图像素坐标）。 */
    private data class EyeEllipse(
        val cx: Int,
        val cy: Int,
        val rx: Int,
        val ry: Int,
        val pupilCx: Int,
        val pupilCy: Int,
        val pupilR: Int,
    )

    /** 虹膜环（椭圆内、瞳孔外）里棕黄色像素的占比：棕黄 = R 偏高且 R>G>B 的暖棕。 */
    private fun amberFractionInIrisRing(bitmap: Bitmap, eye: EyeEllipse): Float {
        var amber = 0
        var total = 0
        var x = eye.cx - eye.rx
        while (x < eye.cx + eye.rx) {
            var y = eye.cy - eye.ry
            while (y < eye.cy + eye.ry) {
                val dx = (x - eye.cx).toFloat() / eye.rx
                val dy = (y - eye.cy).toFloat() / eye.ry
                val dp = kotlin.math.sqrt(
                    (x - eye.pupilCx).toFloat() * (x - eye.pupilCx) +
                        (y - eye.pupilCy).toFloat() * (y - eye.pupilCy),
                )
                if (dx * dx + dy * dy < 1f && dp > eye.pupilR) {
                    val px = bitmap.getPixel(x, y)
                    val r = android.graphics.Color.red(px)
                    val g = android.graphics.Color.green(px)
                    val b = android.graphics.Color.blue(px)
                    if (r in 45..205 && r - g >= 22 && g - b >= 10 && r - b >= 35) amber++
                    total++
                }
                y += 2
            }
            x += 2
        }
        return if (total == 0) 0f else amber.toFloat() / total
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
     * 哪一步的帧差 ≈ 全程走过的路程，就是一帧硬切，弹簧/缓动/次级动作等于没起作用。
     * 分母必须是走过的路程（各步帧差之和），不是首尾净变化：敲键盘是周期动作，
     * 300ms 约 1.8 个快敲周期，首尾净变化可能很小（#2025：最大步进 0.335 > 净变化
     * 0.301，动作本身在动，是断言的分母错了，不是产品跳变）。阈值全是相对量
     * （最大步进 < 路程的 80%），不依赖绝对像素数。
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
        val path = steps.sum()
        assertTrue("干活态 300ms 内应走过可见路程，路程=$path", path > 0.005f)
        val maxStep = steps.maxOrNull() ?: 0f
        assertTrue("干活态动作应连续渐变、不许一帧硬切，最大步进=$maxStep，路程=$path", maxStep < 0.8f * path)
    }

    /**
     * 第五轮第 8 项：状态切换 Crossfade 300ms＋弹簧倾斜——从常态切到聆听，
     * 姿态图淡入淡出、倾斜弹簧回稳，100ms 一采样连采 5 帧：
     * 100ms 时只换了一部分（线性平均色差 < 终态平均色差的 80%），且没有任何一步
     * 扛下全程走过的路程的大头。直接换图会是第一步帧差 ≈ 全程路程，本用例会红。
     * 早期比较不用像素计数分数：淡入中途的颜色已越过计数阈值，分数会饱和到
     * 与终态几乎相等（#2025：100ms 时 0.484 > 终态 0.475，动作本身在渐变，
     * 是度量饱和了，不是产品瞬间换图）；平均色差随混合 alpha 线性变化，
     * 300ms 淡入在 100ms 时约走一半，才能分清渐变与瞬间换图。
     * 最大步进的分母同样是路程（见上一用例）：呼吸＋弹簧回稳让首尾净变化
     * 不再是路程的可靠代理。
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
        val totalMean = centerMeanAbsDiff(before, frames.last())
        val earlyMean = centerMeanAbsDiff(before, frames.first())
        assertTrue("切到聆听态后 100ms 时应已开始换姿态，早期平均色差=$earlyMean", earlyMean > 0f)
        assertTrue("Crossfade 应渐变：100ms 时只换了一部分，早期平均色差=$earlyMean，终态平均色差=$totalMean", earlyMean < 0.8f * totalMean)
        val steps = consecutiveDiffs(listOf(before) + frames)
        val path = steps.sum()
        assertTrue("状态切换应走过可见路程，路程=$path", path > 0.005f)
        val maxStep = steps.maxOrNull() ?: 0f
        assertTrue("状态切换应连续渐变、不许一帧硬切，最大步进=$maxStep，路程=$path", maxStep < 0.8f * path)
    }

    private fun captureFrame(): Bitmap {
        // 模拟器负载高时 captureToImage 内部 forceRedraw 2s 超时（CI #2267）：重试截同一帧，动画时钟不动，帧差证据不变
        var last: Exception? = null
        repeat(3) {
            try {
                composeRule.waitForIdle()
                return composeRule.onRoot().captureToImage().asAndroidBitmap()
            } catch (e: Exception) {
                last = e
                composeRule.waitForIdle()
            }
        }
        throw last ?: IllegalStateException("captureFrame failed")
    }

    private fun consecutiveDiffs(frames: List<Bitmap>): List<Float> =
        frames.zipWithNext { a, b -> centerDifferingPixelFraction(a, b) }

    /**
     * 中心区平均绝对色差（0–255）：与上面的像素计数分数不同，这个量随混合
     * alpha 线性变化——淡入 300ms 在 100ms 时约走一半，平均色差约终态一半；
     * 瞬间换图则 100ms 时已 ≈ 终态。用于分辨渐变与瞬间换图，像素计数分数
     * 在淡入中途会饱和，分不清这两者。
     */
    private fun centerMeanAbsDiff(a: Bitmap, b: Bitmap): Float {
        val sidePx = with(composeRule.density) { 320.dp.toPx().toInt() }
        val w = minOf(a.width, b.width)
        val h = minOf(a.height, b.height)
        val side = minOf(sidePx, w, h)
        val left = (w - side) / 2
        val top = (h - side) / 2
        var sum = 0L
        var total = 0
        var x = left
        while (x < left + side) {
            var y = top
            while (y < top + side) {
                val pa = a.getPixel(x, y)
                val pb = b.getPixel(x, y)
                sum += kotlin.math.abs(android.graphics.Color.red(pa) - android.graphics.Color.red(pb))
                sum += kotlin.math.abs(android.graphics.Color.green(pa) - android.graphics.Color.green(pb))
                sum += kotlin.math.abs(android.graphics.Color.blue(pa) - android.graphics.Color.blue(pb))
                total++
                y += 2
            }
            x += 2
        }
        return if (total == 0) 0f else sum.toFloat() / (total * 3)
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
