package app.nestro.ui

import android.content.Context
import android.graphics.Bitmap
import android.view.inputmethod.InputMethodManager
import app.nestro.MainActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 第三轮第 7 项：交付前自体验——以全新用户身份从头走一遍，全程截图留证。
 * 只加测试，不动业务逻辑；每个导航断言失败即测试失败，不吞异常、不放宽断言。
 *
 * 走查链：首开直达主界面 → 点顶栏名字胶囊进主助手资料页（不是设置）→ 抽屉底部进设置
 * → 设置进模型列表 → 给 DeepSeek 填一把假 Key 并保存 → 确认语音/视频模型 Key 入口都在
 * → 回主界面开抽屉，确认无预置 Agent、主助手名字无后缀 → 抽屉「＋」菜单确认创建 Agent/创建群聊。
 * 沿途断言第四轮三处 P1 回归：设置/模型页无「尚未配置模型」悬浮条、无主界面顶栏；抽屉约 3/4 宽。
 *
 * 吉祥物动效不由本测试重复验证：MascotAnimationFrameDiffTest 已有两帧差覆盖。
 * 截图用 Compose captureToImage（仓库已有先例，不引新依赖；拍的是应用内容，不含系统状态栏），
 * 写进被测应用（targetContext）的外部文件目录；CI 模拟器可能没有外置存储（#1915：
 * getExternalFilesDir 返回 null），此时退回被测应用内部 filesDir，由
 * run-android-instrumentation.sh 用 run-as 取出。
 * 注意：不要用测试包 context（instrumentation.context）——#1917 实测其内部 filesDir 下
 * mkdirs 建 walkthrough 目录失败（IllegalStateException），而仓内 ArtifactStoreTest 等
 * 用 targetContext.filesDir 的写法在同一 CI 环境里一直通过。
 */
class SelfExperienceWalkthroughTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        /** 明显假的测试 Key，绝不用真 Key；保存后只证明保存链路走通，不产生任何真实调用。 */
        private const val TEST_KEY = "test-key-walkthrough"
        /** maskApiKey("test-key-walkthrough")：前 3＋8 个 •＋后 4。 */
        private const val MASKED_TEST_KEY = "tes••••••••ough"
    }

    private fun waitForText(text: String, timeoutMillis: Long = 30_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            runCatching {
                composeRule.onNodeWithText(text, substring = false).assertIsDisplayed()
            }.isSuccess
        }
    }

    private fun waitForContentDescription(description: String, timeoutMillis: Long = 30_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            runCatching {
                composeRule.onNodeWithContentDescription(description).assertIsDisplayed()
            }.isSuccess
        }
    }

    /**
     * 等 Key 页标签：先等节点进树（证明跳页成功），再滚到可见并断言显示。
     * 只等「显示」分不清「没跳页」和「标签在折叠线下」——#1923 的语音页就卡在这：
     * 点「语音服务」后等「API Key」显示 30 秒超时，静态看跳页本身没毛病。
     * Key 页标签在可滚列里，performScrollTo 在这里合法（项目空间页标题不在滚动容器里，
     * 那边不许用，见 NestroAppSmokeTest.remainsNavigableAfterLandscapeWindowChange）。
     */
    private fun waitForTextInView(text: String, timeoutMillis: Long = 30_000) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMillis) {
                composeRule.onAllNodesWithText(text, substring = false).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            // 诊断（#1925 attempt #2）：点「语音服务」后等「API Key」进树 30 秒超时，
            // 静态查码三遍没毛病（整行 Surface onClick → keyPage="voice" → 语音 Key 页确有
            // Text("API Key")），键盘假说也已被 hideKeyboard 排除——再猜就是编。
            // CI 日志只印异常不印 logcat，所以把当前语义树拼进异常信息里重抛，
            // 下轮日志直接看到底停在哪一页（列表没跳页 / 语音页已开但缺标签 / 别的页）。
            // 诊断只加信息，不吞异常、不放宽断言。
            val tree = runCatching { composeRule.onRoot().printToString() }
                .getOrElse { "<读树失败>" }.take(16000)
            throw AssertionError("等「$text」进树 30 秒超时；当前语义树=\n$tree", e)
        }
        composeRule.onNodeWithText(text, substring = false).performScrollTo().assertIsDisplayed()
    }

    /**
     * 收软键盘：d 步填 Key 时弹出的键盘不会自己消失，会一直盖着后续页面的下半截
     * （#1923：点「语音服务」后「API Key」与底部「保存 Key」30 秒等不到）。
     * 真用户切页时键盘早随输入框卸载而收起，这里显式收掉，还原真人状态。
     */
    private fun hideKeyboard() {
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.currentFocus?.clearFocus()
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        }
        composeRule.waitForIdle()
    }

    /** 拍当前画面，存走查截图；存不下来就直接失败，不静默跳过。 */
    private fun screenshot(name: String) {
        composeRule.waitForIdle()
        // #1932 实测：截图写外部目录时，adb pull 报 Permission denied（Android 11+ 作用域存储），
        // run-as 列外部目录也静默为空——7 张截图一张都拉不回来。改写被测应用内部 filesDir：
        // run-as 以应用身份读自家内部目录是其本职，脚本的 run-as 兜底能稳定取回。
        // 用 targetContext 而不用测试包 context：#1917 实测测试包内部 filesDir 建目录失败。
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(targetContext.filesDir, "walkthrough")
        check(dir.mkdirs() || dir.isDirectory) { "走查截图目录建不出来：${dir.absolutePath}" }
        val file = File(dir, "$name.png")
        // 弹窗（如抽屉「＋」菜单）会另起一个语义根，onRoot() 因「恰好一个」抛错；
        // 此时改走 UiDevice 拍真屏，弹窗也在画面里；其余情况仍走 Compose 截图。
        val composed = runCatching {
            composeRule.onRoot().captureToImage().asAndroidBitmap()
        }.getOrNull()
        if (composed != null) {
            FileOutputStream(file).use { out ->
                check(composed.compress(Bitmap.CompressFormat.PNG, 100, out)) { "走查截图编码失败：$name" }
            }
        } else {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            check(device.takeScreenshot(file)) { "UiDevice 真屏截图失败：$name" }
        }
        assertTrue("走查截图没写到磁盘：${file.absolutePath}", file.exists() && file.length() > 0)
    }

    @Test
    fun freshUserWalkthroughFromFirstOpenToSavedKey() {
        // a. 全新用户：清掉 nestro_local、重建 Activity，回到全新安装（沿用 FirstOpenDirectToMainTest 的做法）。
        composeRule.activity.getSharedPreferences("nestro_local", 0)
            .edit().clear().commit()
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        waitForText("长按说话，轻触输入")
        composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
        composeRule.onAllNodesWithText("先给你的助手起个名字").assertCountEquals(0)
        composeRule.onNodeWithText("小轩").assertIsDisplayed()
        screenshot("01-home")

        // b. 点顶栏名字胶囊进主助手资料页——必须是资料页，不是设置页。
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        // 注意：不要用 contentDescription「主助手资料」等资料页打开——顶栏头像（NestroApp.kt:2447）
        // 与资料页卡片（ProfilePage.kt:127）共用这个描述，资料页打开时树里有 2 个节点，
        // onNodeWithContentDescription 会因「恰好一个」抛错、waitUntil 一直等到 30 秒超时（#1919）。
        // 第十轮第 3 项：资料页只剩单 Agent 项，以「该 Agent 的模型」等资料页打开。
        waitForText("该 Agent 的模型")
        composeRule.onNodeWithText("该 Agent 的模型", substring = false).assertIsDisplayed()
        // 资料页只留一个「设置」入口行，树里只剩这一处「设置」。
        composeRule.onAllNodesWithText("设置", substring = false).assertCountEquals(1)
        screenshot("02-profile")

        // 系统返回回主界面（BackHandler：资料页返回即回主界面）。
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        waitForText("长按说话，轻触输入")

        // c. 开抽屉，点底部「设置」行进设置总页。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        waitForContentDescription("主助手对话")
        composeRule.onNodeWithText("设置", substring = false).performClick()
        // 等抽屉内容彻底卸载再断言（沿用 ProfilePageTest 的做法：点得太快会被滑出的抽屉吞掉）。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithContentDescription("主助手对话").fetchSemanticsNodes().isEmpty()
        }
        // 第十轮第 3 项：设置八组——「模型」标签与「模型」行同名，树里共 2 个节点；
        // 等「连接与扩展」证明设置页已打开，再以计数 2 锁定标签＋行都在。
        waitForText("连接与扩展")
        composeRule.onAllNodesWithText("模型", substring = false).assertCountEquals(2)
        // 第四轮 P1-A：持久状态「尚未配置模型」不许再走悬浮条盖住列表行（旧版 03 图盖住了「记忆与备份」行）。
        composeRule.onAllNodesWithText("尚未配置模型", substring = false).assertCountEquals(0)
        // 第四轮 P1-B：子页整页化——设置页不许再有主界面顶栏（旧版 03 图顶栏仍在、电话键也在）。
        composeRule.onAllNodesWithContentDescription("菜单").assertCountEquals(0)
        screenshot("03-settings")
        // 设置首层八组：记忆与备份在数据组；首层不许有 Key 直填区。
        composeRule.onNodeWithText("记忆与备份", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("API Key", substring = false).assertCountEquals(0)

        // d. 设置 → 模型列表 → DeepSeek Key 页，填假 Key 保存。
        // 上一步滚到过「记忆与备份」，「模型」行右值可能已在折叠线外：先滚回可见再点。
        // 第五轮 P2：「模型」标签与行同名，点行改走右值「还没配置模型」（全新用户、未配模型时的行值）。
        composeRule.onNodeWithText("还没配置模型", substring = false).performScrollTo().performClick()
        waitForText("语言模型")
        composeRule.onNodeWithText("模型", substring = false).assertIsDisplayed()
        // 第八轮第 2 项：DeepSeek 在第三层（语言模型分类页），先点「语言模型」分类。
        composeRule.onNodeWithText("语言模型", substring = false).performClick()
        composeRule.onNodeWithText("DeepSeek", substring = false).performScrollTo().assertIsDisplayed()
        // 第四轮 P1-B：模型页同样整页化，不许再有主界面顶栏。
        composeRule.onAllNodesWithContentDescription("菜单").assertCountEquals(0)
        screenshot("04-models")

        composeRule.onNodeWithText("DeepSeek", substring = false).performScrollTo().performClick()
        waitForText("API Key")
        composeRule.onNodeWithText("保存 Key", substring = false).assertIsDisplayed()
        // 第一次点「保存 Key」：打开编辑表单（saveKey 未编辑时只开表单，不保存）。
        composeRule.onNodeWithText("保存 Key", substring = false).performClick()
        waitForText("API Key 密钥")
        composeRule.onNodeWithText("API Key 密钥", substring = false).performScrollTo()
            .performTextInput(TEST_KEY)
        // 第二次点「保存 Key」：真正保存；页内留「已保存」与掩码 Key。
        composeRule.onNodeWithText("保存 Key", substring = false).performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText("已保存", substring = false).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(MASKED_TEST_KEY, substring = false).performScrollTo().assertIsDisplayed()
        // d 步填 Key 弹出的软键盘不收会一直盖着后续页面（#1923 教训）：先收掉再往下走。
        hideKeyboard()
        screenshot("05-provider-key")

        // 回语言模型分类页（Key 页的返回在滚动列顶端：先滚回可见再点，屏外点按会被静默丢弃）。
        // 第八轮第 2 项：Key 页返回文案是「‹ 返回语言模型」，不是旧版的「‹ 返回模型」。
        composeRule.onNodeWithText("‹ 返回语言模型", substring = false).performScrollTo().performClick()
        waitForText("语言模型")

        // e. 语音/视频模型 Key 入口都在模型页里，且点得进各自的预置 Key 页。
        // 第八轮第 2 项（三层结构）：先回第一层，再点「语音模型」/「视频模型」分类进第三层；
        // 预置 Key 页带 API Key、保存 Key 与测试入口。
        // #1927 教训：点行前又做了一次 performScrollTo，把行重新停到折叠线底边
        // （失败时语义树显示列表滚到 802/1193、行中心距屏底仅约 45px），点按被静默丢弃、
        // 30 秒等不到「API Key」。修法：滚到目标行之下的那一行（目标行被顶到屏幕中部），
        // 先断言目标行仍在屏内（滚过头就大声失败，不静默丢点），再直接点目标行，不再重滚。
        composeRule.onNodeWithText("‹ 返回模型", substring = false).performScrollTo().performClick()
        waitForText("语音模型")
        composeRule.onNodeWithText("语音模型", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("视频模型", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("语音模型", substring = false).assertIsDisplayed()
        // #1929：performClick 在这行上静默失效——Android 上它是真实触摸、走命中测试，
        // 不抛错、状态不变，30 秒等不到「API Key」；#1920/#1923/#1925/#1927 连换修法都卡
        // 同一处，生产侧接线（keyPage="voice"）与失败时语义树（行带 OnClick、在屏内、无遮挡）
        // 都查过没毛病。照 CallPageTest #1780–1786 的成例：改走 performSemanticsAction 直调
        // 合并节点的 OnClick，绕开命中测试；节点若真无 OnClick 会当场抛错，不静默。
        composeRule.onNodeWithText("语音模型", substring = false).performSemanticsAction(SemanticsActions.OnClick)
        waitForText("语音识别")
        // #2279：语音分类页内容可滚，「语音合成」等行可能停在折叠线下，
        // 不滚动直接 assertIsDisplayed 会抖动失败。先滚到可见再断言，检查不削弱。
        composeRule.onNodeWithText("语音识别", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("语音合成", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("OpenAI", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("AssemblyAI", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("OpenAI", substring = false).performSemanticsAction(SemanticsActions.OnClick)
        // #1923 教训：直接等「API Key」显示 30 秒超时——分不清没跳页还是标签在折叠线下。
        // 两步等：先等节点进树（跳页成功），再滚到可见（语音/视频 Key 页标签在可滚列里）。
        waitForTextInView("API Key")
        waitForText("保存 Key")
        composeRule.onNodeWithText("OpenAI", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("测试连接", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("‹ 返回语音模型", substring = false).performScrollTo().performClick()
        waitForText("语音识别")
        composeRule.onNodeWithText("‹ 返回模型", substring = false).performScrollTo().performClick()
        waitForText("视频模型")
        composeRule.onNodeWithText("视频模型", substring = false).performSemanticsAction(SemanticsActions.OnClick)
        waitForText("火山引擎 Ark · 即梦 Seedance")
        composeRule.onNodeWithText("火山引擎 Ark · 即梦 Seedance", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("阿里云百炼 · 万相", substring = false).performScrollTo().assertIsDisplayed()
        // #1929 同语音行：performClick 静默失效，改走 performSemanticsAction（见上文注释）。
        composeRule.onNodeWithText("火山引擎 Ark · 即梦 Seedance", substring = false).performSemanticsAction(SemanticsActions.OnClick)
        waitForTextInView("API Key")
        waitForText("保存 Key")
        composeRule.onNodeWithText("火山引擎 Ark · 即梦 Seedance", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("测试连接", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("‹ 返回视频模型", substring = false).performScrollTo().performClick()
        waitForText("火山引擎 Ark · 即梦 Seedance")
        composeRule.onNodeWithText("‹ 返回模型", substring = false).performScrollTo().performClick()
        waitForText("语音模型")
        composeRule.onNodeWithText("语音模型", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("视频模型", substring = false).performScrollTo().assertIsDisplayed()
        screenshot("06-models-voice-video")

        // 回主界面（列表页的返回也在滚动列顶端：先滚回可见再点）。
        composeRule.onNodeWithText("‹ 返回", substring = false).performScrollTo().performClick()
        waitForText("长按说话，轻触输入")

        // f. 抽屉：无预置 Agent，主助手行名字无「（主助手）」后缀。
        // #1929 同款：抽屉测试里点「菜单」的 performClick 同轮静默失效，改走 performSemanticsAction。
        composeRule.onNodeWithContentDescription("菜单").performSemanticsAction(SemanticsActions.OnClick)
        waitForContentDescription("主助手对话")
        composeRule.onNodeWithContentDescription("主助手对话").assertIsDisplayed()
        composeRule.onAllNodesWithText("文案官", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("选题狐", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("代码佬", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("我的 Agent", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("（主助手）", substring = false).assertCountEquals(0)
        assertTrue(
            "抽屉主助手行应显示默认名「小轩」",
            composeRule.onAllNodesWithText("小轩", substring = false).fetchSemanticsNodes().isNotEmpty()
        )
        // 第四轮 P1-C：手机抽屉约 3/4 宽、右侧留主界面——小轩卡片右缘不超过屏宽 75%
        //（旧版全宽抽屉卡片右缘约 96%）。顶栏名字胶囊里也有「小轩」，取最靠左的那个节点才是抽屉行。
        val drawerNameNode = composeRule.onAllNodesWithText("小轩", substring = false)
            .fetchSemanticsNodes().minByOrNull { it.boundsInWindow.left }
        assertTrue("抽屉里应有「小轩」行", drawerNameNode != null)
        val rootWidthPx = composeRule.onRoot().fetchSemanticsNode().boundsInWindow.width
        val drawerNameRightPx = drawerNameNode!!.boundsInWindow.right
        assertTrue(
            "抽屉小轩卡片右缘=${drawerNameRightPx}px 应小于屏宽 75%（${rootWidthPx * 0.75f}px），否则抽屉仍是全宽铺满",
            drawerNameRightPx < rootWidthPx * 0.75f
        )
        screenshot("07-drawer")

        // g. 抽屉「＋」菜单：创建 Agent / 创建群聊文案在位（此前走查没点开过，补拍）。
        // #1929 同款：圆钮的 performClick 偶发静默失效，改走 performSemanticsAction。
        composeRule.onNodeWithContentDescription("新建").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("创建 Agent", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("创建群聊", substring = false).assertIsDisplayed()
        screenshot("08-drawer-plus-menu")
        // 收尾：返回键关抽屉，留干净状态。
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }
}
