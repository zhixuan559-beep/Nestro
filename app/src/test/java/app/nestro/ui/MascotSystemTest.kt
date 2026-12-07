package app.nestro.ui

import android.content.SharedPreferences
import androidx.compose.ui.unit.dp
import app.nestro.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotSystemTest {
    @Test
    fun celebratingWinsOverTypingAndBusy() {
        assertEquals(
            MascotState.Happy,
            deriveMascotState(userTyping = true, busy = true, hasPlan = true, idleSeconds = 0, celebrating = true)
        )
    }

    @Test
    fun typingIsListeningEvenWhenBusy() {
        assertEquals(
            MascotState.Listening,
            deriveMascotState(userTyping = true, busy = true, hasPlan = true, idleSeconds = 0, celebrating = false)
        )
    }

    @Test
    fun busyWithPlanIsWorkingWithoutPlanIsThinking() {
        assertEquals(
            MascotState.Working,
            deriveMascotState(userTyping = false, busy = true, hasPlan = true, idleSeconds = 0, celebrating = false)
        )
        assertEquals(
            MascotState.Thinking,
            deriveMascotState(userTyping = false, busy = true, hasPlan = false, idleSeconds = 0, celebrating = false)
        )
    }

    @Test
    fun idleNinetySecondsIsDozingBeforeThatIsIdle() {
        assertEquals(
            MascotState.Dozing,
            deriveMascotState(userTyping = false, busy = false, hasPlan = false, idleSeconds = 90, celebrating = false)
        )
        assertEquals(
            MascotState.Idle,
            deriveMascotState(userTyping = false, busy = false, hasPlan = false, idleSeconds = 89, celebrating = false)
        )
    }

    @Test
    fun displaySizeFallsBackToMediumOnUnknownOrNull() {
        assertEquals(MascotDisplaySize.Small, MascotDisplaySize.fromStored("small"))
        assertEquals(MascotDisplaySize.Max, MascotDisplaySize.fromStored("max"))
        assertEquals(MascotDisplaySize.Off, MascotDisplaySize.fromStored("off"))
        assertEquals(MascotDisplaySize.Medium, MascotDisplaySize.fromStored("bogus"))
        assertEquals(MascotDisplaySize.Medium, MascotDisplaySize.fromStored(null))
    }

    @Test
    fun displaySizeAvatarSizesMatchDesignThirteen() {
        assertEquals(44.dp, MascotDisplaySize.Small.avatarSize)
        assertEquals(56.dp, MascotDisplaySize.Medium.avatarSize)
        assertEquals(96.dp, MascotDisplaySize.Large.avatarSize)
        // 最大档不住顶栏、住下方大窗，关闭档顶栏中间彻底空：两者都没有顶栏头像尺寸。
        assertNull(MascotDisplaySize.Max.avatarSize)
        assertNull(MascotDisplaySize.Off.avatarSize)
    }

    @Test
    fun saveAndLoadRoundTripsEveryDisplaySize() {
        val prefs = FakeSharedPreferences()
        assertEquals(MascotDisplaySize.Medium, loadMascotDisplaySize(prefs))
        // 逐档存取：曾报“最大档无效”的回归点——存 Max 再读回必须是 Max，不能掉回默认中。
        MascotDisplaySize.values().forEach { size ->
            saveMascotDisplaySize(prefs, size)
            assertEquals(size, loadMascotDisplaySize(prefs))
        }
    }

    @Test
    fun blinkOpennessIsOpenMostOfCycleAndClosesBriefly() {
        assertEquals(1f, blinkOpenness(0L), 0.001f)
        assertEquals(1f, blinkOpenness(2999L), 0.001f)
        assertEquals(0f, blinkOpenness(3090L), 0.001f)
        assertEquals(0f, blinkOpenness(3179L), 0.001f)
        // 第三轮：闭合保持延长到 3300ms，3270ms 时仍全闭。
        assertEquals(0f, blinkOpenness(3270L), 0.001f)
        assertEquals(1f, blinkOpenness(3390L), 0.001f)
        assertEquals(1f, blinkOpenness(3400L), 0.001f)
        // 闭合中点 3045ms 时张开度约一半；睁开中点 3345ms 时张开度约一半。
        assertEquals(0.5f, blinkOpenness(3045L), 0.01f)
        assertEquals(0.5f, blinkOpenness(3345L), 0.01f)
        // 任意时刻都在 [0, 1] 内。
        (0L..6800L step 137).forEach { elapsed ->
            val openness = blinkOpenness(elapsed)
            assertTrue(openness in 0f..1f)
        }
    }

    @Test
    fun blinkEasingIsSmoothNotLinear() {
        // 第五轮第 8 项：闭合/睁开斜坡改 smoothstep——斜坡 1/6 处张开度约 0.926，
        // 线性会是约 0.833；中点仍为 0.5（上一个测试已断言）。
        assertEquals(0.926f, blinkOpenness(3015L), 0.01f)
        assertEquals(0.926f, blinkOpenness(3375L), 0.01f)
    }

    @Test
    fun mouthOpennessOscillatesWithinZeroAndOne() {
        assertEquals(0.5f, mouthOpenness(0L), 0.001f)
        assertEquals(1f, mouthOpenness(65L), 0.01f)
        assertEquals(0.5f, mouthOpenness(130L), 0.01f)
        assertEquals(0f, mouthOpenness(195L), 0.01f)
        assertEquals(0.5f, mouthOpenness(260L), 0.001f)
        (0L..2600L step 13).forEach { elapsed ->
            assertTrue(mouthOpenness(elapsed) in 0f..1f)
        }
    }

    @Test
    fun faceOverlaysOnlyOnDefaultCapybaraImage() {
        assertTrue(faceOverlaysVisible(MascotState.Idle, hasCustomImage = false))
        assertTrue(faceOverlaysVisible(MascotState.Speaking, hasCustomImage = false))
        assertTrue(faceOverlaysVisible(MascotState.Dozing, hasCustomImage = false))
        // 聆听/干活姿态图构图不同，不叠加脸部层。
        assertFalse(faceOverlaysVisible(MascotState.Listening, hasCustomImage = false))
        assertFalse(faceOverlaysVisible(MascotState.Working, hasCustomImage = false))
        // 用户上传图位置未知，不叠加脸部层。
        assertFalse(faceOverlaysVisible(MascotState.Idle, hasCustomImage = true))
    }

    @Test
    fun callMascotStateBindsToRealAudioLevels() {
        // 第十一轮第 8 项：通话三状态与真实电平绑定，不许接通恒说话。
        assertEquals(MascotState.Thinking, deriveCallMascotState(false, true, false, false, false))
        assertEquals(MascotState.Idle, deriveCallMascotState(false, false, true, true, false))
        assertEquals(MascotState.Speaking, deriveCallMascotState(true, false, true, true, false))
        assertEquals(MascotState.Listening, deriveCallMascotState(true, false, true, false, false))
        assertEquals(MascotState.Listening, deriveCallMascotState(true, false, false, false, false))
        // 静音时用户侧不算说话。
        assertEquals(MascotState.Listening, deriveCallMascotState(true, false, true, false, true))
    }

    @Test
    fun gestureMotionOnlyInActiveStates() {
        // 说话/聆听/干活有手势，待机与打盹零手势（静止定版）。
        assertTrue(kotlin.math.abs(mascotGestureRotation(MascotState.Speaking, 0.25f)) > 2f)
        assertTrue(mascotGestureBobDp(MascotState.Listening, 0.25f) > 0f)
        assertTrue(kotlin.math.abs(mascotGestureRotation(MascotState.Working, 0.25f)) > 1f)
        assertTrue(kotlin.math.abs(mascotGestureRotation(MascotState.Thinking, 0.25f)) > 1f)
        listOf(MascotState.Idle, MascotState.Dozing, MascotState.Happy).forEach { state ->
            assertEquals(0f, mascotGestureRotation(state, 0.25f), 0.001f)
            assertEquals(0f, mascotGestureBobDp(state, 0.25f), 0.001f)
        }
    }

    @Test
    fun imageResPicksPoseVariantsOnlyForListeningAndWorking() {
        assertEquals(R.drawable.mascot_capybara_listen, mascotImageRes(MascotState.Listening))
        assertEquals(R.drawable.mascot_capybara_work, mascotImageRes(MascotState.Working))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Idle))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Thinking))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Speaking))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Happy))
        assertEquals(R.drawable.mascot_capybara, mascotImageRes(MascotState.Dozing))
    }
}

/** 最小内存版 SharedPreferences，只够存取字符串档位；其余方法按接口补齐。 */
private class FakeSharedPreferences : SharedPreferences {
    private val strings = mutableMapOf<String, String>()

    override fun getAll(): Map<String, *> = strings.toMap()
    override fun getString(key: String?, defValue: String?): String? =
        if (key == null) defValue else strings[key] ?: defValue
    override fun getStringSet(key: String?, defValues: Set<String>?): Set<String>? = defValues
    override fun getInt(key: String?, defValue: Int): Int = defValue
    override fun getLong(key: String?, defValue: Long): Long = defValue
    override fun getFloat(key: String?, defValue: Float): Float = defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = defValue
    override fun contains(key: String?): Boolean = key != null && strings.containsKey(key)
    override fun edit(): SharedPreferences.Editor = FakeEditor()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class FakeEditor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, String?>()
        private var clearAll = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            if (key != null) pending[key] = value
            return this
        }
        override fun putStringSet(key: String?, values: Set<String>?): SharedPreferences.Editor = this
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = this
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = this
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = this
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = this
        override fun remove(key: String?): SharedPreferences.Editor {
            if (key != null) pending[key] = null
            return this
        }
        override fun clear(): SharedPreferences.Editor {
            clearAll = true
            return this
        }
        override fun commit(): Boolean {
            apply()
            return true
        }
        override fun apply() {
            if (clearAll) strings.clear()
            pending.forEach { (key, value) -> if (value == null) strings.remove(key) else strings[key] = value }
            pending.clear()
            clearAll = false
        }
    }
}
