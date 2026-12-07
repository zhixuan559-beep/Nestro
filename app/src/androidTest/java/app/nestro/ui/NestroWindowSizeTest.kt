package app.nestro.ui

import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue

class NestroWindowSizeTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val windowSizes = listOf(
        DpSize(320.dp, 720.dp),
        DpSize(393.dp, 852.dp),
        DpSize(673.dp, 900.dp),
        DpSize(840.dp, 900.dp),
        DpSize(1200.dp, 900.dp)
    )

    // 第四轮 P1-C：抽屉已改悬浮层、主内容常驻，不再 if/else 卸载；等节点出现仍是
    // 防导航异步的便宜做法（#1758 两失败同款时序问题），点「菜单」前先等它。
    private fun waitForNodeWithContentDescription(description: String) {
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * 第四轮 P1-B：子页已整页化、无主界面顶栏，子页回主界面走系统返回，不再点「菜单」/「打开资料页」。
     * 返回可能是多级，按输入框占位文案判定已回到对话页，最多按 5 次；
     * 5 次后仍未回对话页就由末尾 waitUntil 大声失败，不静默。
     * 注意：本文件用 createComposeRule()，没有 activity/activityRule 属性（本文件
     * topBarStaysBelowStatusBarAndCutout 的注释已记），故不用
     * composeRule.activity.onBackPressedDispatcher。
     * #1988 教训（勿改回 UiDevice）：返回键必须直接走当前 Activity 的
     * OnBackPressedDispatcher，不要走 UiDevice.pressBack() 的全局注入——
     * #1988 里 5 次全局返回全被送进了模拟器里残留的 launcher ANR 弹窗窗口
     * （logcat 原文：InputDispatcher "Waiting to send key to Window{... Application
     * Not Responding: com.android.launcher3}"，每次 "Timed out waiting 1000ms
     * for command and events"），App 一次没收到，30 秒超时；生产侧 BackHandler
     * 本身一次返回就能回 home。直接调 dispatcher 不依赖窗口焦点，测的仍是
     * 同一条生产返回链。ActivityLifecycleMonitorRegistry 拿当前 resumed 的
     * Activity（createComposeRule 宿主就是 ComponentActivity）；拿不到时才
     * 回落 UiDevice 全局注入，并打印走哪条路，方便下次定位。
     */
    private fun pressBack() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var dispatched = false
        instrumentation.runOnMainSync {
            val activity = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED).firstOrNull() as? ComponentActivity
            if (activity != null) {
                activity.onBackPressedDispatcher.onBackPressed()
                dispatched = true
            }
        }
        if (!dispatched) {
            println("NestroWindowSizeTest backToChat: no resumed ComponentActivity, fallback UiDevice.pressBack()")
            androidx.test.uiautomator.UiDevice.getInstance(instrumentation).pressBack()
        }
    }

    private fun backToChat() {
        repeat(5) {
            if (composeRule.onAllNodesWithText("长按说话，轻触输入").fetchSemanticsNodes().isNotEmpty()) return
            pressBack()
            composeRule.waitForIdle()
        }
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
            }.isSuccess
        }
    }

    @Test(timeout = 300_000)
    fun keepsPrimaryNavigationUsableAcrossPhoneFoldableAndTabletWindowWidths() {
        val windowSize = mutableStateOf(windowSizes.first())
        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(windowSize.value)) {
                NestroApp()
            }
        }

        val destinations = listOf(
            // 精简后的设置导航项：主助手行、设置 › 知识库/生成的文件/MCP、以及抽屉底部「设置」。
            // 输入框占位文案只在对话页出现，用它判定已进对话页，不受残留消息影响。
            Triple("小轩", "长按说话，轻触输入", false),
            Triple("知识库", "本地知识库", true),
            Triple("生成的文件", "生成的文件", true),
            Triple("MCP", "MCP 工具中心", true),
            Triple("设置", "设置", false)
        )

        windowSizes.forEach { size ->
            composeRule.runOnIdle { windowSize.value = size }
            composeRule.waitForIdle()
            destinations.forEach { (navigationLabel, pageTitle, viaSettings) ->
                if (viaSettings) {
                    waitForNodeWithContentDescription("菜单")
                    composeRule.onNodeWithContentDescription("菜单").performClick()
                    composeRule.waitUntil(timeoutMillis = 30_000) {
                        composeRule.onAllNodesWithText("设置").fetchSemanticsNodes().isNotEmpty()
                    }
                    composeRule.onNodeWithText("设置", substring = false).performClick()
                    composeRule.waitUntil(timeoutMillis = 30_000) {
                        composeRule.onAllNodesWithContentDescription("主助手对话").fetchSemanticsNodes().isEmpty() &&
                            composeRule.onAllNodesWithText("连接与扩展").fetchSemanticsNodes().isNotEmpty()
                    }
                } else {
                    waitForNodeWithContentDescription("菜单")
                    composeRule.onNodeWithContentDescription("菜单").performClick()
                }
                // 真机回归第 9 项（#1861）：「设置」已钉在抽屉底部、不随列表滚动，
                // performScrollTo 要求可滚动祖先，在钉死行上抛错；钉死行直接点，其余行仍先滚后点。
                if (navigationLabel == "小轩") {
                    // 第三轮第 3 项：主助手行不再带「（主助手）」后缀，行文案就是名字本身；
                    // 顶栏名字胶囊也是「小轩」，按文案找会撞车，改按行的 contentDescription 定位。
                    composeRule.onNodeWithContentDescription("主助手对话")
                        .performScrollTo()
                        .performClick()
                } else if (navigationLabel == "设置") {
                    composeRule.onNodeWithText(navigationLabel, substring = true).performClick()
                } else {
                    composeRule.onNodeWithText(navigationLabel, substring = true)
                        .performScrollTo()
                        .performClick()
                }
                composeRule.waitForIdle()
                println("NestroWindowSizeTest checking size=$size destination=$navigationLabel title=$pageTitle")
                // 页面切换是异步的，标题在断言瞬间可能尚未完成显示；等它真正显示出来再断言，避免时序抖动。
                composeRule.waitUntil(timeoutMillis = 30_000) {
                    runCatching {
                        composeRule.onNodeWithText(pageTitle, substring = false).assertIsDisplayed()
                    }.isSuccess
                }
                composeRule.onNodeWithText(pageTitle, substring = false).assertIsDisplayed()
                // 第四轮 P1-B：每站看完都回主界面，下一站才能从顶栏（菜单/名字胶囊）出发。
                backToChat()
            }
            // Agent 页在设置 › Agent 与能力 › Agent 与群聊（第十轮第 3 项）。
            waitForNodeWithContentDescription("菜单")
            composeRule.onNodeWithContentDescription("菜单").performClick()
            composeRule.waitUntil(timeoutMillis = 30_000) {
                composeRule.onAllNodesWithText("设置").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("设置", substring = false).performClick()
            composeRule.waitUntil(timeoutMillis = 30_000) {
                composeRule.onAllNodesWithContentDescription("主助手对话").fetchSemanticsNodes().isEmpty() &&
                    composeRule.onAllNodesWithText("连接与扩展").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Agent 与群聊", substring = false).performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 30_000) {
                runCatching {
                    composeRule.onNodeWithText("Agent 与群聊", substring = false).assertIsDisplayed()
                }.isSuccess
            }
            composeRule.onNodeWithText("Agent 与群聊", substring = false).assertIsDisplayed()
            // #1987 同款：Agent 页看完也要回主界面——下一尺寸第一站「小轩」等「菜单」，
            // 子页无顶栏（P1-B），不回就 30 秒超时；每站回主界面的规矩同样适用这一站。
            backToChat()
        }
    }

    @Test(timeout = 300_000)
    fun keepsPhoneAgentAndCalendarOutOfPrimaryNavigationAcrossWindowWidths() {
        val windowSize = mutableStateOf(windowSizes.first())
        composeRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(windowSize.value)) {
                NestroApp()
            }
        }

        windowSizes.forEach { size ->
            composeRule.runOnIdle { windowSize.value = size }
            composeRule.waitForIdle()
            waitForNodeWithContentDescription("菜单")
            composeRule.onNodeWithContentDescription("菜单").performClick()
            composeRule.onAllNodesWithText("手机自动化").assertCountEquals(0)
            composeRule.onAllNodesWithText("日历").assertCountEquals(0)
            composeRule.onAllNodesWithText("任务中心").assertCountEquals(0)
            composeRule.onAllNodesWithText("自动化").assertCountEquals(0)
            composeRule.onAllNodesWithText("项目空间").assertCountEquals(0)
            composeRule.onAllNodesWithText("最近对话").assertCountEquals(0)
            // 第十轮第 3 项：抽屉底部只留「设置」，没有「连接你的应用/通讯应用/工具与扩展」行；
            // 抽屉打开时窄屏主内容已卸载，「菜单」圆钮不在树里、点它收不起来（#1758 失败根因）。
            // 真用户收抽屉靠返回键或点一行进对话——这里点主助手行回对话页收起。
            // 第三轮第 3 项：行文案就是「小轩」，与顶栏名字胶囊撞车，改按行的 contentDescription 定位。
            composeRule.onAllNodesWithText("连接你的应用", substring = false).assertCountEquals(0)
            composeRule.onAllNodesWithText("通讯应用", substring = false).assertCountEquals(0)
            composeRule.onNodeWithText("设置", substring = false).assertIsDisplayed()
            composeRule.onNodeWithContentDescription("主助手对话")
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()
        }
    }

    // 真机回归第 6 项：顶栏吃系统 insets，吉祥物完整落在状态栏/挖孔下方。
    // targetSdk 35 下系统强制全面屏，顶栏不吃 insets 时头像 top 只有 Row 的 2dp
    // 垂直内边距，必然撞进状态栏/挖孔区；吃 insets 后 top 应不小于状态栏高。
    // 允差 2dp：呼吸/倾斜的 graphicsLayer 会让头像布局上缘浮动约 1dp 以内。
    // 坐标系注意（#1858 唯一失败根因）：头像 top 必须用 boundsInWindow（窗口坐标），
    // 不能用 boundsInRoot。测试 activity 不是全面屏窗口，decor 已把内容区顶到状态栏
    // 下方、同时把 statusBars insets 消费掉——此时 statusBarsPadding 是空操作，
    // boundsInRoot.top 只有 Row 的 2dp（实测 5.0px），而 decorView.rootWindowInsets
    // 读到的却是窗口级原始状态栏高 63px，两边根本不是同一坐标系。窗口坐标下头像
    // top = 状态栏高 + 2dp，两边口径一致；真机全面屏时 statusBarsPadding 同样把
    // 头像顶到状态栏高之下，同一断言在两种窗口模式下都成立。
    @Test(timeout = 300_000)
    fun topBarStaysBelowStatusBarAndCutout() {
        // createComposeRule() 没有 activity 属性：用 LocalView.current 抓承载组合的
        // View，再读它的 rootWindowInsets（同一窗口的状态栏高）。
        var contentView: View? = null
        composeRule.setContent {
            contentView = LocalView.current
            NestroApp()
        }
        waitForNodeWithContentDescription("主助手资料")
        composeRule.waitForIdle()
        val statusBarPx = contentView?.rootWindowInsets
            ?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        assertTrue("测试环境应有状态栏高度，否则本用例无法验证顶栏是否避开挖孔", statusBarPx > 0)
        // 本项目 Compose 版本没有单节点 fetchSemanticsNode() 扩展（#1857 编译失败）：
        // 走全仓通用的集合版 fetchSemanticsNodes().first()。
        // 坐标系用 boundsInWindow（窗口坐标，见上文 #1858 注释），不是 boundsInRoot。
        val avatarTopPx = composeRule.onAllNodesWithContentDescription("主助手资料")
            .fetchSemanticsNodes().first().boundsInWindow.top
        val tolerancePx = with(composeRule.density) { 2.dp.toPx() }
        assertTrue(
            "顶栏头像 top=${avatarTopPx}px 应不小于状态栏高 ${statusBarPx}px（允差 ${tolerancePx}px）",
            avatarTopPx + tolerancePx >= statusBarPx,
        )
    }

    // 真机回归第 9 项：抽屉照设计图 02 排整齐——顶部吃系统 insets（搜索圆钮不撞状态栏），
    // 底部连接/设置区钉在抽屉底部，不随列表滚动、不被折到屏外。
    // 坐标系用 boundsInWindow（窗口坐标，见 #1858 注释）；测试 activity 非全面屏，
    // decor 已把内容区顶到状态栏下方，statusBarsPadding 在此是空操作，窗口坐标下
    // 搜索钮 top = 状态栏高 + 12dp；真机全面屏时 statusBarsPadding 同样把它顶到
    // 状态栏高之下，同一断言在两种窗口模式下都成立。
    // 钉底断言：设置行 bottom 应落在窗口底部 80dp 以内（手势条＋16dp 垫底，允差放足）；
    // 旧布局里设置行跟在 Agent 列表后面，短列表时只到半屏高，必然失败。
    @Test(timeout = 300_000)
    fun drawerTopStaysBelowStatusBarAndBottomActionsStayPinned() {
        var contentView: View? = null
        composeRule.setContent {
            contentView = LocalView.current
            NestroApp()
        }
        waitForNodeWithContentDescription("菜单")
        // #1929：点「菜单」的 performClick 本轮静默失效（真实触摸走命中测试，不抛错、抽屉不开，
        // 30 秒等不到「主助手对话」；该用例此前四轮全过，属同款偶发）。照 CallPageTest #1780–1786
        // 的成例改走 performSemanticsAction 直调合并节点的 OnClick，绕开命中测试。
        composeRule.onNodeWithContentDescription("菜单").performSemanticsAction(SemanticsActions.OnClick)
        // 抽屉开合是 if/else 二选一：等主助手行出现再断言，避免动画时序抖动。
        // （第三轮第 3 项：预置 Agent 已删，Agent 为空时「我的 Agent」标题不再出现，改等主助手行。）
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithContentDescription("主助手对话").assertIsDisplayed()
            }.isSuccess
        }
        composeRule.waitForIdle()
        val statusBarPx = contentView?.rootWindowInsets
            ?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        assertTrue("测试环境应有状态栏高度，否则本用例无法验证抽屉是否避开挖孔", statusBarPx > 0)
        val searchTopPx = composeRule.onAllNodesWithContentDescription("搜索")
            .fetchSemanticsNodes().first().boundsInWindow.top
        val tolerancePx = with(composeRule.density) { 2.dp.toPx() }
        assertTrue(
            "抽屉搜索钮 top=${searchTopPx}px 应不小于状态栏高 ${statusBarPx}px（允差 ${tolerancePx}px）",
            searchTopPx + tolerancePx >= statusBarPx,
        )
        // 底部区钉在抽屉底部：设置行不经 performScrollTo 即直接可见，且贴近窗口底部；
        // 第十轮第 3 项后底部只剩设置一行。
        composeRule.onNodeWithText("设置", substring = false).assertIsDisplayed()
        composeRule.onAllNodesWithText("连接你的应用", substring = false).assertCountEquals(0)
        val windowHeightPx = statusBarPx + (contentView?.height ?: 0)
        assertTrue("测试环境应有内容高度，否则钉底断言无法验证", (contentView?.height ?: 0) > 0)
        val settingsBottomPx = composeRule.onAllNodesWithText("设置")
            .fetchSemanticsNodes().first().boundsInWindow.bottom
        val bottomTolerancePx = with(composeRule.density) { 80.dp.toPx() }
        assertTrue(
            "抽屉设置行 bottom=${settingsBottomPx}px 应贴近窗口底部 ${windowHeightPx}px（允差 ${bottomTolerancePx}px）",
            settingsBottomPx + bottomTolerancePx >= windowHeightPx,
        )
    }
}
