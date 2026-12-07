package app.nestro.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 第十一轮第 4 项：逐层返回——设置两层、资料页、MCP 分组页、模型配置三层。 */
class NavigationBackStackTest {
    @Test
    fun settingsSubPageReturnsToSettingsThenHome() {
        var stack = NavigationBackStack.record(emptyList(), "home", "settings")
        stack = NavigationBackStack.record(stack, "settings", "mcp")
        val first = NavigationBackStack.pop(stack)!!
        assertEquals("settings", first.first)
        val second = NavigationBackStack.pop(first.second)!!
        assertEquals("home", second.first)
        assertNull(NavigationBackStack.pop(second.second))
    }

    @Test
    fun profileReturnsToSourcePageNotHome() {
        var stack = NavigationBackStack.record(emptyList(), "home", "experts")
        stack = NavigationBackStack.record(stack, "experts", "profile")
        assertEquals("experts", NavigationBackStack.pop(stack)!!.first)
    }

    @Test
    fun returningToRootClearsStack() {
        var stack = NavigationBackStack.record(emptyList(), "home", "settings")
        stack = NavigationBackStack.record(stack, "settings", "home")
        assertEquals(emptyList<String>(), stack)
    }

    @Test
    fun samePageAndDuplicateSourceDoNotStack() {
        var stack = NavigationBackStack.record(emptyList(), "home", "settings")
        stack = NavigationBackStack.record(stack, "settings", "settings")
        stack = NavigationBackStack.record(stack, "home", "models")
        assertEquals(listOf("home"), stack)
    }

    @Test
    fun modelConfigThreeLayersPopOneAtATime() {
        assertEquals("category:voice", modelKeyPageParent("voice-preset:deepseek-tts"))
        assertEquals("category:video", modelKeyPageParent("video-preset:seedance"))
        assertEquals("category:image", modelKeyPageParent("image-preset:flux"))
        assertEquals("category:language", modelKeyPageParent("provider:deepseek"))
        assertEquals("category:voice", modelKeyPageParent("voice"))
        assertNull(modelKeyPageParent("category:voice"))
        assertNull(modelKeyPageParent(null))
    }
}
