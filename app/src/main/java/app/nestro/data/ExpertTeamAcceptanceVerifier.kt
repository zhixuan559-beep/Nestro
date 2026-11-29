package app.nestro.data

/**
 * 专家团工作包程序化验收校验（P1-5）。
 *
 * 背景：此前专家团验收完全依赖主模型自检——工作包 success 只代表执行成功，
 * 模型口头核对 acceptance_criteria 即可判通过，存在静默谎报通过的可能。
 * 本校验把验收标准中可硬判的部分变成事实，追加进 expert_team.run 的工具结果，
 * 主模型在验收时不可推翻：
 * 1. 执行状态类：工作包没有结果记录，或状态不是 success → 不通过（无成果可验）。
 * 2. 产物存在类：验收标准提到文件名且含「生成／产出／保存」类动词时，
 *    查产物库（ArtifactStore）是否真实落盘；声称产出但未落盘 → 不通过。
 * 无法归类的标准返回 UNVERIFIABLE，原样交给主模型核对，不谎报、不代判。
 *
 * 诚实边界：
 * - 只校验存在性，不校验归属：产物库暂无按包归属记录，文件存在仍需主模型
 *   核对内容是否符合标准；不要把 PASS 读成「内容已审过」。
 * - 按包记录的工具调用结果目前不在执行器输出里，工具成功类暂以工作包
 *   执行状态作为信号；不要凭成员输出文本推断工具调用成功。
 */
enum class AcceptanceVerdict {
    /** 可硬判且通过：要求的文件已落盘。 */
    PASS,

    /** 可硬判且不通过：执行未成功，或声称产出的文件未落盘。 */
    FAIL,

    /** 无法程序化判定：标准无可硬判的文件名，交由主模型核对。 */
    UNVERIFIABLE
}

data class PackageAcceptanceCheck(
    val packageId: String,
    val verdict: AcceptanceVerdict,
    val reason: String
)

object ExpertTeamAcceptanceVerifier {
    private val FILE_NAME_PATTERN = Regex(
        """[^\s，。、；：！？、"'「」『』()（）\[\]{}<>|/\\]+?\.(md|markdown|txt|doc|docx|pdf|xls|xlsx|ppt|pptx|csv|json|png|jpg|jpeg|webp|gif|mp3|mp4|html|htm|zip)\b"""
    )
    private val QUOTED_NAME_PATTERN = Regex("""[「『“"]([^「」『』“”"]+)[」』”"]""")
    private val PRODUCE_VERBS = listOf("生成", "产出", "保存", "输出", "交付", "写出", "整理成", "形成")
    // 验收标准常写「保存为报告.pdf」——文件名前的产出动词不是文件名的一部分，
    // 提取时去掉（取最后一个动词后的部分），否则会把「保存为报告.pdf」当成文件名去查库。
    private val VERB_PREFIX_PATTERN = Regex(""".*(?:(?:保存|生成|产出|输出|交付|写出)为|(?:整理成|形成))""")

    /** 去掉文件名前的产出动词前缀（如「保存为」「生成」），无前缀时原样返回。 */
    private fun stripProduceVerbPrefix(raw: String): String {
        val match = VERB_PREFIX_PATTERN.find(raw) ?: return raw
        val rest = raw.substring(match.value.length)
        return rest.ifBlank { raw }
    }

    /**
     * 从验收标准中提取要求产出的文件名／标题。
     * 只认已知扩展名的文件名（避免把日期「2026.11.29」误当文件名）；
     * 无扩展名的引述标题只在标准含产出动词时才认。
     */
    fun extractExpectedFileNames(criteria: String): List<String> {
        val found = linkedSetOf<String>()
        FILE_NAME_PATTERN.findAll(criteria).forEach { match ->
            val raw = match.value.substringAfterLast('/').substringAfterLast('\\').trim()
            val name = stripProduceVerbPrefix(raw)
            if (name.isNotBlank() && name.length <= 120) found += name
        }
        if (PRODUCE_VERBS.any { criteria.contains(it) }) {
            QUOTED_NAME_PATTERN.findAll(criteria).forEach { match ->
                val name = match.groupValues[1].trim()
                if (name.isNotEmpty() && name.length <= 100 &&
                    !name.contains('。') && !name.contains('，') && !name.contains('；')
                ) {
                    found += name
                }
            }
        }
        return found.take(8)
    }

    private fun artifactMatchesExpected(artifact: ArtifactRecord, expected: String): Boolean {
        val stem = expected.substringBeforeLast('.').trim()
        if (stem.length < 2) return false
        val title = artifact.title.trim()
        if (title.isEmpty()) return false
        return title.equals(stem, ignoreCase = true) ||
            title.contains(stem, ignoreCase = true) ||
            stem.contains(title, ignoreCase = true) ||
            artifact.fileName.equals(expected, ignoreCase = true)
    }

    /**
     * 对单个工作包做程序化验收。
     * [result] 为该包的执行结果（缺失即 FAIL）；[artifacts] 为当前项目
     * 在执行结束时产物库中的全部记录（调用方负责读取，读取失败时不要
     * 传空列表冒充「无产物」，应直接返回 UNVERIFIABLE）。
     */
    fun verifyPackageAcceptance(
        pkg: ExpertWorkPackage,
        result: ExpertWorkPackageResult?,
        artifacts: List<ArtifactRecord>
    ): PackageAcceptanceCheck {
        if (result == null) {
            return PackageAcceptanceCheck(
                pkg.id, AcceptanceVerdict.FAIL, "工作包没有执行结果记录，无法验收"
            )
        }
        if (result.status != "success") {
            val detail = result.error.ifBlank { "无错误说明" }.take(200)
            return PackageAcceptanceCheck(
                pkg.id, AcceptanceVerdict.FAIL,
                "工作包执行状态为「${result.status}」（$detail），无有效成果可验收"
            )
        }
        val expected = extractExpectedFileNames(pkg.acceptanceCriteria)
        if (expected.isEmpty()) {
            return PackageAcceptanceCheck(
                pkg.id, AcceptanceVerdict.UNVERIFIABLE,
                "验收标准无可硬判的文件名，交由主模型按标准逐项核对"
            )
        }
        val missing = expected.filter { name ->
            artifacts.none { artifactMatchesExpected(it, name) }
        }
        if (missing.isNotEmpty()) {
            val existing = artifacts.map { it.title }.distinct().take(10)
            return PackageAcceptanceCheck(
                pkg.id, AcceptanceVerdict.FAIL,
                "验收标准要求产出" + missing.joinToString("、") { "「$it」" } +
                    "，但产物库中没有对应文件（现有产物：" +
                    (if (existing.isEmpty()) "无" else existing.joinToString("、") { "「$it」" }) + "）"
            )
        }
        return PackageAcceptanceCheck(
            pkg.id, AcceptanceVerdict.PASS,
            "验收标准要求的文件均已落盘：" + expected.joinToString("、") { "「$it」" }
        )
    }

    fun verifyAll(
        plan: ExpertProjectPlan,
        result: ExpertProjectExecutionResult,
        artifacts: List<ArtifactRecord>
    ): List<PackageAcceptanceCheck> =
        plan.packages.map { pkg ->
            verifyPackageAcceptance(
                pkg,
                result.packageResults.firstOrNull { it.packageId == pkg.id },
                artifacts
            )
        }

    /**
     * 渲染追加进 projectResultContext 的校验小节。
     * 含硬性声明「标为不通过的工作包必须返工；以上程序化校验结果为硬性事实，不可推翻」，
     * 主模型在验收提示词约束下看到它。
     */
    fun renderVerificationSection(checks: List<PackageAcceptanceCheck>): String {
        if (checks.isEmpty()) return ""
        return buildString {
            append("【程序化验收校验（硬性事实，不可推翻）】\n")
            checks.forEach { check ->
                val label = when (check.verdict) {
                    AcceptanceVerdict.PASS -> "通过"
                    AcceptanceVerdict.FAIL -> "不通过"
                    AcceptanceVerdict.UNVERIFIABLE -> "无法程序化判定"
                }
                append("- 工作包 ").append(check.packageId).append("：").append(label)
                    .append("——").append(check.reason).append("\n")
            }
            append("标为不通过的工作包必须返工；以上程序化校验结果为硬性事实，不可推翻。")
        }
    }
}
