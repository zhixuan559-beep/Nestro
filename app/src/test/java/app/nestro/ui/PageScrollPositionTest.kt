package app.nestro.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure JVM tests for [PageScrollPositionRegistry]:
 * - scroll offsets and lazy-list positions are saved, clamped, and restored by page key;
 * - forward navigation clears stale destination state (except root chat), while back navigation preserves it;
 * - nested prefix clearing ("settings:", "models:") resets child layers only on fresh forward entry;
 * - snapshot export/restore preserves positions across rememberSaveable recreation.
 */
class PageScrollPositionTest {

    @Test
    fun savesAndClampsScrollOffsetAndLazyPosition() {
        val registry = PageScrollPositionRegistry()

        registry.saveScrollOffset("settings:root", 420)
        registry.saveLazyPosition("plugins", 3, 48)
        assertEquals(ScrollPosition(value = 420), registry.get("settings:root"))
        assertEquals(ScrollPosition(index = 3, offset = 48), registry.get("plugins"))

        // Negative values clamp to 0; blank keys are ignored.
        registry.saveScrollOffset("settings:root", -15)
        registry.saveLazyPosition("plugins", -2, -9)
        registry.saveScrollOffset("", 100)
        registry.saveLazyPosition("   ", 5, 10)
        assertEquals(ScrollPosition(value = 0), registry.get("settings:root"))
        assertEquals(ScrollPosition(index = 0, offset = 0), registry.get("plugins"))
        assertEquals(ScrollPosition(), registry.get(""))
        assertEquals(ScrollPosition(), registry.get("   "))
    }

    @Test
    fun backNavigationPreservesScrollWhileForwardClearsDestinationExceptRoot() {
        val registry = PageScrollPositionRegistry()
        registry.saveScrollOffset("home", 220)
        registry.saveScrollOffset("settings:root", 560)
        registry.saveScrollOffset("artifacts", 310)

        // Forward from settings -> artifacts clears stale artifacts scroll, keeps settings:root.
        registry.onNavigate("settings", "artifacts", isBack = false)
        assertEquals(560, registry.get("settings:root").value)
        assertEquals(0, registry.get("artifacts").value)

        // Back from artifacts -> settings preserves settings:root.
        registry.saveScrollOffset("artifacts", 140)
        registry.onNavigate("artifacts", "settings", isBack = true)
        assertEquals(560, registry.get("settings:root").value)

        // Returning to root chat never clears root chat's scroll entry.
        registry.onNavigate("settings", "home", isBack = false)
        assertEquals(220, registry.get("home").value)
    }

    @Test
    fun settingsAndModelsMultiLayerBackNavigationPreservesParentScrollPositions() {
        val registry = PageScrollPositionRegistry()
        var backStack = emptyList<String>()

        // Enter settings fresh from home -> clears any old settings:* entries.
        backStack = NavigationBackStack.record(backStack, "home", "settings")
        registry.onNavigate("home", "settings", isBack = false)
        registry.clearPrefix("settings:")
        registry.saveScrollOffset("settings:root", 780)

        // Enter second-level settings detail (backup), then return back to settings:root.
        registry.clear("settings:backup")
        registry.saveScrollOffset("settings:backup", 190)
        assertEquals(780, registry.get("settings:root").value)

        // Enter first-level subpage (models) from settings:root, navigate 3 layers deep, and pop back.
        backStack = NavigationBackStack.record(backStack, "settings", "models")
        registry.onNavigate("settings", "models", isBack = false)
        registry.clearPrefix("models:")
        registry.saveScrollOffset("models:root", 150)

        val categoryPage = "category:language"
        assertEquals(null, modelKeyPageParent(categoryPage))
        registry.clear("models:$categoryPage")
        registry.saveScrollOffset("models:$categoryPage", 480)

        val providerPage = "provider:deepseek"
        assertEquals("category:language", modelKeyPageParent(providerPage))
        registry.clear("models:$providerPage")
        registry.saveScrollOffset("models:$providerPage", 300)

        // Pop provider -> category:language preserves 480; pop category:language -> models:root preserves 150.
        assertEquals(480, registry.get("models:$categoryPage").value)
        assertEquals(150, registry.get("models:root").value)

        // Pop models -> settings preserves settings:root 780.
        val poppedToSettings = NavigationBackStack.pop(backStack)!!
        assertEquals("settings", poppedToSettings.first)
        registry.onNavigate("models", poppedToSettings.first, isBack = true)
        assertEquals(780, registry.get("settings:root").value)
    }

    @Test
    fun snapshotExportAndRestoreRoundTripsAllPositions() {
        val original = PageScrollPositionRegistry()
        original.saveScrollOffset("settings:root", 640)
        original.saveScrollOffset("knowledge", 215)
        original.saveLazyPosition("plugins", 4, 32)

        val snapshot = original.exportSnapshot()
        val restored = PageScrollPositionRegistry().apply { restoreSnapshot(snapshot) }

        assertEquals(ScrollPosition(value = 640), restored.get("settings:root"))
        assertEquals(ScrollPosition(value = 215), restored.get("knowledge"))
        assertEquals(ScrollPosition(index = 4, offset = 32), restored.get("plugins"))
    }
}
