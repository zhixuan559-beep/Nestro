package app.nestro.ui

import app.nestro.MainActivity
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import org.junit.Rule
import org.junit.Test

class NestroAppSmokeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    /**
     * 第四轮 P1-B：子页已整页化、无主界面顶栏，子页回主界面走系统返回，不再点「菜单」。
     * 返回可能是多级（工具页 → 目录页 → 对话页），按输入框占位文案判定已回到对话页，最多按 5 次；
     * 5 次后仍未回对话页就由末尾 waitUntil 大声失败，不静默。
     */
    private fun backToChat() {
        repeat(5) {
            if (composeRule.onAllNodesWithText("长按说话，轻触输入").fetchSemanticsNodes().isNotEmpty()) return
            composeRule.activityRule.scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.onBackPressed()
            }
            composeRule.waitForIdle()
        }
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
            }.isSuccess
        }
    }

    @Test
    fun mainScreenRendersApplicationHeader() {
        // 改版新 a 步：顶栏标题「Nestro」已撤，顶栏只剩抽屉圆钮、助手胶囊、电话圆钮。
        composeRule.onNodeWithContentDescription("菜单").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("电话").assertIsDisplayed()
    }
    @Test
    fun opensConversationHistoryFromProfilePage() {
        // 改版第 c 步：抽屉「更多」组已撤，最近对话改走资料页（顶栏名字胶囊进）。
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        composeRule.onNodeWithText("最近对话", substring = true).performScrollTo().performClick()

        composeRule.onNodeWithText("搜索会话标题与内容").assertIsDisplayed()
        composeRule.onNodeWithText("＋ 新建对话").assertIsDisplayed()
    }

    @Test
    fun systemBackReturnsFromToolPageToChat() {
        composeRule.onNodeWithContentDescription("菜单").performClick()
        // 改版第 b 步：工具目录改走抽屉底部「连接你的应用」。
        // 真机回归第 9 项（#1861）：底部区已钉死、不随列表滚动，performScrollTo 要求可滚动祖先，
        // 在钉死行上抛「Semantic Node has no parent layout with a Scroll SemanticsAction」；直接点。
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        composeRule.onNodeWithText("工具与扩展", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("模型管理").performClick()
        // 第三轮第 5 项（效果图 15）：模型列表页标题改成「模型」。
        composeRule.onNodeWithText("模型", substring = false).assertIsDisplayed()

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()

        // 返回是异步导航，聊天页标题在断言瞬间可能尚未完成显示；等它真正显示出来再断言，避免时序抖动。
        // 不以空态标题「有什么可以帮忙？」为准：套件里先跑的测试可能已留存消息，恢复后空态标题不再出现；
        // 输入框占位文案只在对话页出现，用它判定已回到对话页，不受残留消息影响。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
    }

    @Test
    fun systemBackClosesNavigationDrawerWithoutLeavingChat() {
        composeRule.onNodeWithContentDescription("菜单").performClick()
        // 第三轮第 3 项：预置 Agent 已删，Agent 为空时「我的 Agent」标题不再出现；
        // 改用抽屉里常驻的主助手行（contentDescription「主助手对话」）判定抽屉开合。
        composeRule.onNodeWithContentDescription("主助手对话").assertIsDisplayed()

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }

        composeRule.onNodeWithText("有什么可以帮忙？").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("主助手对话").assertCountEquals(0)
    }

    @Test
    fun toolsDirectoryListsEveryManagementDestination() {
        // 改版第 b 步：工具目录改走抽屉底部「连接你的应用」。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()

        listOf(
            "模型管理",
            "双模型比较",
            "语音",
            "Skills",
            "工作流",
            "插件",
            "MCP",
            "能力与授权",
            "记忆管理",
            "知识库",
            "产物库",
            "媒体工作区",
            "代码工作区",
            "Git 工作区"
        ).forEach { destination ->
            composeRule.onNodeWithText(destination, substring = false)
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun opensProjectSpacesFromProfilePage() {
        // 改版第 c 步：抽屉「更多」组已撤，项目空间改走资料页（顶栏名字胶囊进）。
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        composeRule.onNodeWithText("项目空间", substring = true).performScrollTo().performClick()

        composeRule.onNodeWithText("每个空间拥有独立会话与项目指令。", substring = true).assertIsDisplayed()
    }

    @Test
    fun opensVoiceInputGuidanceFromToolsDirectory() {
        composeRule.onNodeWithContentDescription("菜单").performClick()
        // 改版第 b 步：工具目录改走抽屉底部「连接你的应用」。
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        composeRule.onNodeWithText("语音", substring = false).performClick()

        composeRule.onNodeWithText("语音输入与输出").assertIsDisplayed()
        composeRule.onNodeWithText(
            "语音输入：在聊天输入框按住麦克风说话，松开后由 Android 系统识别服务转写并发送。",
            substring = true
        ).assertIsDisplayed()
    }


    @Test
    fun opensKnowledgeBaseAndReturnsToNewConversation() {
        // #1927：本方法在 #1923/#1925 attempt #2 都通过，#1927 崩在涟漪动画
        // （Animators may only be run on Looper threads，涟漪按压交互被测试帧时钟线程接走，
        // 堆栈里无测试方法帧）。偶发、与测试代码行号无关：每次点按前等帧时钟空闲，
        // 降低按压交互撞上重组帧的概率。生产代码未动——真机主线程自带 Looper，不会崩。
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("菜单").performClick()
        // 改版第 b 步：工具目录改走抽屉底部「连接你的应用」。
        composeRule.waitForIdle()
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        // “知识库”是工具页第 11 个入口，手机屏下在折叠线以下：直接点按会把触摸注到屏外坐标、被静默丢弃，
        // 页面切不过去（#1645 即因此在 :118 找不到“本地知识库”节点）。先滚到可见再点（同文件 :85/:93 既有模式）。
        composeRule.waitForIdle()
        composeRule.onNodeWithText("知识库", substring = false).performScrollTo().performClick()

        composeRule.onNodeWithText("本地知识库").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()
        // 第四轮 P1-B：知识库是子页、无主界面顶栏，回主界面走系统返回，不再点「菜单」。
        backToChat()
        composeRule.onNodeWithContentDescription("菜单").performClick()
        // 改版第 b 步：抽屉里不再有「新建对话」行，点主助手行回主对话。
        // 第三轮第 3 项：行文案就是「小轩」，与顶栏名字胶囊撞车，改按行的 contentDescription 定位。
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("主助手对话").performClick()
        // 改版新 a 步：顶栏标题「Nestro」已撤，用只在对话页出现的输入框占位文案判定已回到对话页。
        composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
    }

    @Test
    fun opensWorkflowAndSettingsDestinations() {
        composeRule.onNodeWithContentDescription("菜单").performClick()
        // 改版第 b 步：工具目录改走抽屉底部「连接你的应用」。
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        composeRule.onNodeWithText("工作流", substring = false).performClick()
        composeRule.onNodeWithText("工作流").assertIsDisplayed()
        composeRule.onNodeWithText("自动调度").performClick()
        composeRule.onNodeWithText("本机保存 · 支持重复日程与后台提醒").assertIsDisplayed()
        composeRule.onNodeWithText("返回工作流").performClick()
        composeRule.onNodeWithText("工作流").assertIsDisplayed()

        // 第四轮 P1-B：工作流是子页、无主界面顶栏，回主界面走系统返回，不再点「菜单」。
        backToChat()
        composeRule.onNodeWithContentDescription("菜单").performClick()
        // 真机回归第 2 轮：设置只走抽屉底部，不再从资料页进。
        composeRule.onNodeWithText("设置", substring = false).performClick()
        composeRule.onNodeWithText("设置", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("记忆与备份", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("本地数据备份").assertIsDisplayed()
    }

    @Test
    fun modelSettingsCanBeOpenedFromToolsDirectory() {
        // 改版第 b 步：模型管理改走抽屉底部「连接你的应用」→ 工具目录。
        // 第三轮第 5 项（效果图 15）：模型页第一层标题是「模型」。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        composeRule.onNodeWithText("模型管理").performClick()
        composeRule.onNodeWithText("模型", substring = false).assertIsDisplayed()
    }

    @Test
    fun modelFirstLayerShowsProvidersKeyUsageAndAdvanced() {
        // 第八轮第 2 项（三层结构）：模型页第一层只剩三个大类＋自定义服务商；
        // 预置厂家在第三层（点「语言模型」进），Key、用量、高级设置、测试入口随服务商 Key 页走。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        composeRule.onNodeWithText("模型管理").performClick()
        composeRule.onNodeWithText("模型", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("语言模型", substring = false).assertIsDisplayed()
        // 第一层是整页滚动的 Column，下面的行可能在折叠线下——先滚到可见再断言（#1910）。
        composeRule.onNodeWithText("语音模型", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("视频模型", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("自定义服务商", substring = false).performScrollTo().assertIsDisplayed()
        // 预置厂家名只在第三层出现，第一层不许直接堆出来。
        composeRule.onAllNodesWithText("DeepSeek", substring = false).assertCountEquals(0)
        // 列表页不再展开 Key 表单、用量卡、高级设置卡。
        composeRule.onAllNodesWithText("API Key", substring = false).assertCountEquals(0)
        composeRule.onAllNodesWithText("用量", substring = false).assertCountEquals(0)
        // 点「语言模型」进第三层，再点 DeepSeek 进独立 Key 页：掩码 Key、用量、高级设置、测试入口都在这里。
        composeRule.onNodeWithText("语言模型", substring = false).performClick()
        composeRule.onNodeWithText("DeepSeek", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("DeepSeek", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("API Key", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("用量", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("累计成功请求", substring = false).performScrollTo().assertIsDisplayed()
        // 第八轮第 2 项：每个配置下面都有测试入口（在 Key 页折叠线下，先滚到可见再断言，#2095）。
        composeRule.onNodeWithText("测试连接", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("保存 Key", substring = false).assertIsDisplayed()
        // Key 页里的「高级设置」行（按行右值定位，组标签同名）进高级设置层。
        composeRule.onNodeWithText("角色 / 推理 / 备用模型", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("高级设置", substring = false).assertIsDisplayed()
        composeRule.onNodeWithText("保存模型配置").performScrollTo().assertIsDisplayed()
    }


    @Test
    fun sendingWithoutAModelShowsActionableConfigurationGuidance() {
        composeRule.activity.getSharedPreferences("nestro_local", 0)
            .edit()
            .clear()
            .commit()
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        // 启动恢复是异步的：必须等它真正落定再建会话、再输入。只等空态标题消失并不可靠——
        // 慢模拟器上恢复（读 Room 全量会话＋初始化模型）常超过 15 秒，等满就继续会撞上恢复后到的
        // 快照覆盖：消息发进旧会话的长列表底部、气泡屏外不可见，三次重试也救不回来（#1719–#1724、
        // #1730 均是这副症状：提示在、用户消息不在、滑到底仍为 0）。
        // restore() 成功后会把 room_storage_initialized 置 true，直接等这个标志位才是恢复落定的信号；
        // 恢复失败（Room 不可用）时标志位不出现，等满 90 秒就按旧逻辑继续，不因此硬失败。
        runCatching {
            composeRule.waitUntil(timeoutMillis = 90_000) {
                composeRule.activity.getSharedPreferences("nestro_local", 0)
                    .getBoolean("room_storage_initialized", false)
            }
        }
        // 标志位只证明 restore() 已返回，其后快照落到界面上还要一个主线程轮转；等空闲后再看标题。
        composeRule.waitForIdle()
        runCatching {
            composeRule.waitUntil(timeoutMillis = 15_000) {
                composeRule.onAllNodesWithText("有什么可以帮忙？").fetchSemanticsNodes().isEmpty()
            }
        }

        // 恢复会选中 Room 里残留的旧会话（套件先跑的测试留下的消息都在里面），提示追加在长列表底部、
        // 节点未合成时 waitUntil 里的 performScrollTo 永远找不到它，盲重发也救不回来；
        // 先开一个全新空会话再发送，提示就是列表里唯二的消息之一，不依赖滚动也能直接显示。
        // 注意抽屉里的「新建对话」只回首页不建会话，要去「最近对话」页点「＋ 新建对话」按钮才建空会话。
        // 改版第 c 步：抽屉「更多」组已撤，最近对话改走资料页——先点主助手行收起抽屉回对话页，
        // 再点顶栏名字胶囊进资料页（窄屏下抽屉开着时主内容已卸载，胶囊不在树里）。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        // 第三轮第 3 项：预置 Agent 已删，Agent 为空时「我的 Agent」标题不再出现，改等主助手行。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithContentDescription("主助手对话").assertIsDisplayed()
            }.isSuccess
        }
        // 第三轮第 3 项：行文案就是「小轩」，与顶栏名字胶囊撞车，改按行的 contentDescription 定位。
        composeRule.onNodeWithContentDescription("主助手对话").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithContentDescription("打开资料页").assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("模型与用量", substring = false).assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("最近对话", substring = true).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("＋ 新建对话").assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("＋ 新建对话").performClick()
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
            }.isSuccess
        }
        // 新会话建好后必须是空的才往下走：若此时空态标题不在屏上，说明视图里仍是恢复出的旧会话
        // 长列表，消息发进去会沉底不可见——直接停在这里报出来，别等发送断言再含糊失败。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("有什么可以帮忙？").assertIsDisplayed()
            }.isSuccess
        }

        // 发送键是输入胶囊右端的独立黑圆钮（改版新 a 步：打字后才冒出，不再是输入框的 trailingIcon）；
        // 它与输入框是兄弟节点，仍走未合并树找图标节点、再点它的父节点（Surface 的 clickable 宿主），才是真正点发送。
        // 注意：只看“用户消息文本出现”会误判——没发出去时输入框里本身就含这行字；
        // 真正落地的标志是两者同时成立：草稿被消费（占位文案重现）且消息气泡里出现该文本。
        // 输入框按可编辑节点找（hasSetTextAction），不依赖占位文案：重发时若草稿还在，
        // 占位文案节点已不在语义树里，按它找会直接抛错。
        val userPrompt = "第十项异常态回归"
        var sendLanded = false
        // 诊断用：把复合断言拆开，末次尝试的三段状态写进失败信息（第 300 轮计划）——
        // 点击前草稿是否还在、点击后占位文案是否重现、用户气泡是否出现，三者各指一个不同的失败分支。
        var lastDraftPresentBeforeClick = false
        var lastPlaceholderShown = false
        var lastPromptShown = false
        repeat(3) {
            if (sendLanded) return@repeat
            runCatching {
                composeRule.onNode(hasSetTextAction()).performTextClearance()
            }
            composeRule.onNode(hasSetTextAction()).performTextInput(userPrompt)
            // 占位文案节点不在树里 = 草稿还在输入框里；若它已出现，说明草稿在点击前就被抹掉，发送按钮是禁用的。
            lastDraftPresentBeforeClick = composeRule.onAllNodesWithText("长按说话，轻触输入")
                .fetchSemanticsNodes().isEmpty()
            composeRule.onNodeWithContentDescription("发送", useUnmergedTree = true).onParent().performClick()
            sendLanded = runCatching {
                // 先等草稿被消费（占位文案重现）——只证明发送按钮点了且输入被清空。
                composeRule.waitUntil(timeoutMillis = 10_000) {
                    lastPlaceholderShown = runCatching {
                        composeRule.onNodeWithText("长按说话，轻触输入").assertIsDisplayed()
                    }.isSuccess
                    lastPlaceholderShown
                }
                // 续诊（#2033）：气泡是否可见还取决于列表滚到了哪——无模型提示追加后自动滚动
                // 会把列表推到底，视口只剩提示一条时，刚发的用户气泡在上一条、尚未合成进树，
                // 直接判 displayed 会误判为没发出去（#2033 三次重试 Room 里 3 条用户＋3 条提示
                // 都在，语义树里用户文本节点却是 0）。
                // 续诊（#2082）：#2033 的 onRoot().swipeDown() 救不回来——根节点中心点落在
                // 配对横幅上（横幅不可滚动，消息列表在它下方），手势根本没滚到列表；
                // 完整语义树证实：6 次 swipeUp 后列表仍停在 ScrollAxisRange value=3000/maxValue=3100。
                // 改在已在树里的提示节点上往下长滑——手势起点落在列表内，内容往下走，
                // 才能把上一条的用户气泡滑进视口。先直判，找不到就这样滑再判，最多滑两次；
                // 气泡本就在列表里，滑回来一定找得到，找不到才是真没落地。
                lastPromptShown = runCatching {
                    composeRule.onNodeWithText(userPrompt, substring = true).assertIsDisplayed()
                }.isSuccess
                if (!lastPromptShown) {
                    repeat(2) {
                        if (lastPromptShown) return@repeat
                        runCatching {
                            composeRule.onNodeWithText("还没有配置模型", substring = true)
                                .performTouchInput {
                                    swipe(
                                        start = center,
                                        end = center.copy(y = height * 1.5f),
                                        durationMillis = 300
                                    )
                                }
                            composeRule.waitForIdle()
                        }
                        lastPromptShown = runCatching {
                            composeRule.onNodeWithText(userPrompt, substring = true).assertIsDisplayed()
                        }.isSuccess
                    }
                }
                lastPlaceholderShown && lastPromptShown
            }.getOrDefault(false)
        }
        // 三次都没发出去就直接失败，别拖到提示等待再超时——定位信息更明确。
        // 续诊（#1723 的三段状态只证明“草稿被消费、气泡未现”，分不清是哪一路）：
        // 无模型提示状态出现 = sendPrompt 无模型分支跑过（消息已追加进 messages）；
        // 用户文本节点数 = 0 表示消息已不在状态里，≥1 表示在树里但不可见（屏外/长列表）；
        // 空态标题出现 = messages 已被清空。
        if (!sendLanded) {
            val statusShown = composeRule.onAllNodesWithText("请先配置模型 API")
                .fetchSemanticsNodes().isNotEmpty()
            val promptNodeCount = composeRule.onAllNodesWithText(userPrompt, substring = true)
                .fetchSemanticsNodes().size
            // 续诊（#1724 的四段状态分不清“在长列表底部屏外”与“根本不在当前列表里”）：
            // 提示文本与用户文本是同一次发送里相邻追加的两条消息——提示在、用户不在，
            // 说明用户消息被单独丢了；两者都不在，再看往回滑后用户文本是否出现。
            val tipNodeCount = composeRule.onAllNodesWithText("还没有配置模型", substring = true)
                .fetchSemanticsNodes().size
            val promptNodeCountUnmerged = composeRule.onAllNodesWithText(
                userPrompt, substring = true, useUnmergedTree = true
            ).fetchSemanticsNodes().size
            // 续诊（#2082）：上面这 6 次 onRoot().swipeUp() 同样没滚到列表（起点在横幅上），
            // 且方向也反了——用户气泡在提示的上一条，要往回滑才能把它滑进视口，
            // 滑到底永远看不到它。改在提示节点上往下长滑三次再计数。
            runCatching {
                repeat(3) {
                    composeRule.onNodeWithText("还没有配置模型", substring = true)
                        .performTouchInput {
                            swipe(
                                start = center,
                                end = center.copy(y = height * 1.5f),
                                durationMillis = 300
                            )
                        }
                    composeRule.waitForIdle()
                }
            }
            val promptNodeCountAfterScroll = composeRule.onAllNodesWithText(userPrompt, substring = true)
                .fetchSemanticsNodes().size
            val emptyStateShown = composeRule.onAllNodesWithText("有什么可以帮忙？")
                .fetchSemanticsNodes().isNotEmpty()
            // 续诊（#1736）：prefs 的 conversations_v1 在 Room 迁移后是冻结的旧快照——
            // ConversationPreferencesStore.saveConversationList 在 room_storage_initialized 时直接 return，
            // 所以“记录在场=false”量的是死快照，回答不了保存侧。本轮直接读 Room：当前会话在库里有没有用户文本。
            // 库里有用户消息 = 追加/保存侧没问题，问题在显示侧；库里没有 = 保存侧就丢了。
            // 持久化 effect 是 300ms 防抖，探针轮询最多 5 秒，等快照落库再下结论。
            var roomProbe = "未取到"
            runCatching {
                val prefs = composeRule.activity.getSharedPreferences("nestro_local", 0)
                val activeId = prefs.getString("active_conversation_id", "").orEmpty()
                val app = composeRule.activity.application as app.nestro.NestroApplication
                var savedMessages = kotlinx.coroutines.runBlocking {
                    app.conversationPersistenceService.loadMessages(activeId)
                }
                val deadline = System.currentTimeMillis() + 5_000
                while ((savedMessages == null || savedMessages.isEmpty()) && System.currentTimeMillis() < deadline) {
                    Thread.sleep(500)
                    savedMessages = kotlinx.coroutines.runBlocking {
                        app.conversationPersistenceService.loadMessages(activeId)
                    }
                }
                val saved = savedMessages.orEmpty()
                val savedUserCount = saved.count { it.role == "user" && it.content.contains(userPrompt) }
                val savedTipCount = saved.count { it.content.contains("还没有配置模型") }
                roomProbe = "当前会话id=$activeId，Room记录在场=${savedMessages != null}，保存消息数=${saved.size}，" +
                    "用户消息已保存=$savedUserCount，提示已保存=$savedTipCount"
            }.onFailure { roomProbe = "探针失败：${it.message}" }
            // 续诊（#1737）：Room 已证实 3 条用户消息入库，保存侧无问题；但语义树里用户文本节点为 0、
            // 提示为 1、空态不在——显示侧仍未定性。把整棵语义树快照进失败信息，看看到底哪些文本在树上：
            // 是只有提示没有用户（messages 丢了用户消息）、还是旧会话的长列表（恢复盖回了旧会话）、
            // 还是提示来自抽屉预览等别的节点。只改测试，不动生产代码。
            val treeDump = runCatching {
                composeRule.onRoot().printToString().replace("\n", " | ").take(6000)
            }.getOrDefault("树快照失败")
            throw AssertionError(
                "发送三次均未落地：末次点击前草稿在场=$lastDraftPresentBeforeClick，" +
                    "占位文案重现=$lastPlaceholderShown，用户气泡出现=$lastPromptShown；" +
                    "无模型提示状态=$statusShown，用户文本节点数=$promptNodeCount，空态标题出现=$emptyStateShown；" +
                    "提示文本节点数=$tipNodeCount，未合并树用户文本节点数=$promptNodeCountUnmerged，" +
                    "往回滑后用户文本节点数=$promptNodeCountAfterScroll；Room探针：$roomProbe；语义树：$treeDump"
            )
        }

        // 无模型提示是 send 处理里同步追加的 ChatMessage；新会话只有两条消息，无需滚动即可见。
        // 续诊（#1998）：60 秒等不到提示，且语义树显示列表已滚到 500/600——那是长列表，不是两条消息的新会话。
        // 两种可能：① 提示在旧会话长列表底部、折叠线下未合成，performScrollTo 够不着它；
        // ② 发送走了模型调用分支（配置非空）根本没追加提示。
        // 下面的 Room 探针直接区分两者：提示已入库 = 分支跑过、只是显示侧没翻到；提示未入库 = 分支没跑。
        // 配置探针只记 baseUrl/model 是否为空与 Key 是否为空，不记 Key 本身。
        val tipText =
            "还没有配置模型。进入「模型管理」，填写兼容 OpenAI Chat Completions 的 API 地址、模型名称和 Key。"
        // 等提示：每轮先试 performScrollTo，找不到就把列表滑到底再试——
        // 提示若在长列表底部未合成，滑到底才能把它合成进树；总预算仍是 60 秒。
        var tipShown = false
        val tipDeadline = System.currentTimeMillis() + 60_000
        while (!tipShown && System.currentTimeMillis() < tipDeadline) {
            tipShown = runCatching {
                composeRule.waitUntil(timeoutMillis = 5_000) {
                    runCatching {
                        composeRule.onNodeWithText(tipText).performScrollTo().assertIsDisplayed()
                    }.isSuccess
                }
                true
            }.getOrDefault(false)
            if (!tipShown && System.currentTimeMillis() < tipDeadline) {
                runCatching {
                    composeRule.onRoot().performTouchInput { swipeUp() }
                    composeRule.waitForIdle()
                }
            }
        }
        if (!tipShown) {
            // 续诊（#2006）：探针此前在 60 秒等待前取值，快照持久化还没落库时读到的
            // Room=0 是发送后的瞬时状态，不是失败时的状态；改到失败时现取，诊断才准。
            // 配置探针只记 baseUrl/model 是否为空与 Key 是否为空，不记 Key 本身。
            var roomProbeAfterSend = "未取到"
            runCatching {
                val prefs = composeRule.activity.getSharedPreferences("nestro_local", 0)
                val activeId = prefs.getString("active_conversation_id", "").orEmpty()
                val app = composeRule.activity.application as app.nestro.NestroApplication
                var savedMessages = kotlinx.coroutines.runBlocking {
                    app.conversationPersistenceService.loadMessages(activeId)
                }
                val deadline = System.currentTimeMillis() + 5_000
                while ((savedMessages == null || savedMessages.isEmpty()) && System.currentTimeMillis() < deadline) {
                    Thread.sleep(500)
                    savedMessages = kotlinx.coroutines.runBlocking {
                        app.conversationPersistenceService.loadMessages(activeId)
                    }
                }
                val saved = savedMessages.orEmpty()
                val savedUserCount = saved.count { it.role == "user" && it.content.contains(userPrompt) }
                val savedTipCount = saved.count { it.content.contains("还没有配置模型") }
                roomProbeAfterSend = "当前会话id=$activeId，Room记录在场=${savedMessages != null}，保存消息数=${saved.size}，" +
                    "用户消息已保存=$savedUserCount，提示已保存=$savedTipCount"
            }.onFailure { roomProbeAfterSend = "探针失败：${it.message}" }
            var configProbe = "未取到"
            runCatching {
                val prefs = composeRule.activity.getSharedPreferences("nestro_local", 0)
                val repo = app.nestro.model.ModelConfigurationRepository(composeRule.activity.applicationContext)
                val activeConfig = repo.readActiveConfig()
                configProbe = "active配置：baseUrl非空=${activeConfig.baseUrl.isNotBlank()}，model=${activeConfig.model}，" +
                    "apiKey非空=${activeConfig.apiKey.isNotBlank()}；active_model_registry_id=" +
                    (prefs.getString("active_model_registry_id", "") ?: "") +
                    "，active_model_profile_id=" + (prefs.getString("active_model_profile_id", "") ?: "")
            }.onFailure { configProbe = "探针失败：${it.message}" }
            val statusShown = composeRule.onAllNodesWithText("请先配置模型 API")
                .fetchSemanticsNodes().isNotEmpty()
            val tipNodeCount = composeRule.onAllNodesWithText(tipText, substring = true)
                .fetchSemanticsNodes().size
            val tipNodeCountUnmerged = composeRule.onAllNodesWithText(
                tipText, substring = true, useUnmergedTree = true
            ).fetchSemanticsNodes().size
            val treeDump = runCatching {
                composeRule.onRoot().printToString().replace("\n", " | ").take(6000)
            }.getOrDefault("树快照失败")
            throw AssertionError(
                "无模型提示 60 秒未出现：无模型状态行=$statusShown，提示节点数=$tipNodeCount，" +
                    "未合并树提示节点数=$tipNodeCountUnmerged；Room探针：$roomProbeAfterSend；" +
                    "配置探针：$configProbe；语义树：$treeDump"
            )
        }
        // 续诊（#1854 attempt 2）：首个 waitUntil 已见过提示显示，但紧跟的单次 assertIsDisplayed 仍撞上
        // 一次瞬时未定态而失败（"The component is not displayed!"，:401）——waitUntil 成功只证明某一刻
        // 可见，不证明下一毫秒仍可见。末断言同样改走 waitUntil，给瞬时重组/滚动留 10 秒容限；意图不变：
        // 提示必须显示出来且稳定可见。
        composeRule.waitUntil(timeoutMillis = 10_000) {
            runCatching {
                composeRule.onNodeWithText(
                    "还没有配置模型。进入「模型管理」，填写兼容 OpenAI Chat Completions 的 API 地址、模型名称和 Key。"
                ).performScrollTo().assertIsDisplayed()
            }.isSuccess
        }
    }

    @Test
    fun modelConfigurationFormShowsValidationInsteadOfSavingIncompleteData() {
        // 改版第 b 步：模型管理改走抽屉底部「连接你的应用」→ 工具目录。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        composeRule.onNodeWithText("模型管理").performClick()
        composeRule.onNodeWithText("模型", substring = false).assertIsDisplayed()
        // 第三轮第 5 项（效果图 15/16）：保存配置表单沉到服务商 Key 页里的「高级设置」。
        // 第八轮第 2 项：DeepSeek 在第三层，先点「语言模型」分类。
        composeRule.onNodeWithText("语言模型", substring = false).performClick()
        composeRule.onNodeWithText("DeepSeek", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("角色 / 推理 / 备用模型", substring = false).performScrollTo().performClick()

        composeRule.onNodeWithText("保存模型配置").performScrollTo().performClick()

        composeRule.onNodeWithText("配置名称需为 1 到 40 个字符").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun modelConnectionTestStaysDisabledUntilRequiredFieldsAreProvided() {
        // 改版第 b 步：模型管理改走抽屉底部「连接你的应用」→ 工具目录。
        // 第三轮第 5 项（效果图 15/16）：连接测试沉到服务商 Key 页里的「高级设置」。
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        composeRule.onNodeWithText("模型管理").performClick()
        // 第八轮第 2 项：DeepSeek 在第三层，先点「语言模型」分类。
        composeRule.onNodeWithText("语言模型", substring = false).performClick()
        composeRule.onNodeWithText("DeepSeek", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("角色 / 推理 / 备用模型", substring = false).performScrollTo().performClick()

        composeRule.onNodeWithText("测试当前编辑配置")
            .performScrollTo()
            .assertIsNotEnabled()
    }

    @Test
    fun remainsNavigableAfterLandscapeWindowChange() {
        try {
            composeRule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            composeRule.waitForIdle()

            // 改版第 c 步：抽屉「更多」组已撤，项目空间改走资料页（顶栏名字胶囊进）。
            composeRule.onNodeWithContentDescription("打开资料页").performClick()
            // 资料页经 Crossfade 异步切换，横屏重组后内容可能晚于点击返回；
            // 先等「项目空间」真正出现再滚到可见并点击，避免时序抖动。
            // #1963 attempt 2 教训（此前 #1709/#1921/#1923 同款 30 秒超时）：
            // 旧写法把 performScrollTo 包进 waitUntil 轮询——页未打开或滚动祖先
            // 未就绪时每次都抛错，30 秒等不到。改成两段：先等行进树（不滚，滚动
            // 状态不影响进树），再滚一次断言；内容已铺满无需滚动时 performScrollTo
            // 会抛错，行本身已可见即可。首次点击若落在横屏重建未稳的顶栏上导致
            // 页没打开，重进一次（点胶囊是幂等的，已在资料页时再点无动作）。
            val rowAppeared = runCatching {
                composeRule.waitUntil(timeoutMillis = 20_000) {
                    runCatching {
                        composeRule.onNodeWithText("项目空间", substring = true).assertExists()
                    }.isSuccess
                }
                true
            }.getOrDefault(false)
            if (!rowAppeared) {
                composeRule.onNodeWithContentDescription("打开资料页").performClick()
                composeRule.waitUntil(timeoutMillis = 30_000) {
                    runCatching {
                        composeRule.onNodeWithText("项目空间", substring = true).assertExists()
                    }.isSuccess
                }
            }
            runCatching {
                composeRule.onNodeWithText("项目空间", substring = true).performScrollTo().assertIsDisplayed()
            }.onFailure {
                composeRule.onNodeWithText("项目空间", substring = true).assertIsDisplayed()
            }
            runCatching {
                composeRule.onNodeWithText("项目空间", substring = true).performScrollTo().performClick()
            }.onFailure {
                composeRule.onNodeWithText("项目空间", substring = true).performClick()
            }
            // 横屏重组后新页标题可能晚于点击返回；先等它真正显示再断言。
            // 注意：项目空间页标题在非滚动 Column 顶端（NestroApp.kt:4619），performScrollTo 在无滚动祖先的
            // 节点上抛错、waitUntil 永远等不到——06:14 那轮加的「先滚再断言」就是这么把 #1923 等成 30 秒超时的。
            // 这里只等显示，不滚。
            composeRule.waitUntil(timeoutMillis = 30_000) {
                runCatching {
                    composeRule.onNodeWithText("项目空间", substring = false).assertIsDisplayed()
                }.isSuccess
            }
            composeRule.onNodeWithText("项目空间", substring = false).assertIsDisplayed()
        } finally {
            composeRule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }


    @Test
    fun expertTemplateLibraryStartsEmptyWithoutBuiltIns() {
        // 第四轮第 3 项（2026-12-02）：不预置任何 Agent，内置模板已清；模板库默认是空的，
        // 计数 0 个、空态文案可见，搜不到任何内置项。
        // 改版第 c 步：Agent 页改走顶栏名字胶囊 → 资料页 →「Agent」行。
        composeRule.onNodeWithContentDescription("打开资料页").performClick()
        composeRule.onNodeWithText("Agent", substring = false).performScrollTo().performClick()
        composeRule.onNodeWithText("模板库").performClick()

        // 计数行在弹窗可滚动列内，可能位于折叠线以下；先滚到可见再断言。
        composeRule.onNodeWithText("内置模板 0 个 · 自定义模板 0 个").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("没有匹配的模板。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("搜索模板名称、说明或指令").performScrollTo().performTextInput("风险审查员")
        // 搜索过滤是异步的，过滤结果在断言瞬间可能尚未完成显示；等它真正显示出来再断言，避免时序抖动。
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("没有匹配的模板。").performScrollTo().assertIsDisplayed()
            }.isSuccess
        }
        composeRule.onNodeWithText("深度研究员", substring = true).assertIsNotDisplayed()
    }

    @Test
    fun phoneAgentIsNotExposedAsPrimaryNavigationDestination() {
        composeRule.onNodeWithContentDescription("菜单").performClick()
        composeRule.onAllNodesWithText("手机自动化").assertCountEquals(0)
        // 改版第 b 步：工具目录改走抽屉底部「连接你的应用」。
        composeRule.onNodeWithText("连接你的应用", substring = true).performClick()
        composeRule.onAllNodesWithText("手机自动化").assertCountEquals(0)
    }

}
