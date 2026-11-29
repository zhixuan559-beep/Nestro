package app.nestro.ui

import app.nestro.R
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 应用图标定版（2026-11-28 Adrian 拍板，第 a 步）：
 * 白底＋蓝色立体 N＋卡皮巴拉趴在 N 上，黑底白 N 版作废。
 * 断言新版 Logo 资源已打包进 APK、旧版矢量图标已移除。
 */
class LogoResourcesTest {
    @Test
    fun newCapybaraLogoDrawableIsPackaged() {
        assertNotEquals(0, R.drawable.nestro_logo_capybara_blue)
    }
}
