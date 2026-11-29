package app.nestro.ui

import android.content.SharedPreferences
import androidx.compose.ui.unit.dp
import app.nestro.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
