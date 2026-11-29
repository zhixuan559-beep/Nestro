package app.nestro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpertTeamAcceptanceVerifierTest {
    private fun pkg(id: String, criteria: String) = ExpertWorkPackage(
        id = id,
        memberName = "研究员",
        instruction = "做事",
        acceptanceCriteria = criteria
    )

    private fun successResult(id: String) = ExpertWorkPackageResult(
        packageId = id, memberName = "研究员", status = "success", output = "已完成"
    )

    private fun artifact(title: String) = ArtifactRecord(
        id = "00000000-0000-0000-0000-000000000001",
        projectId = "project-1",
        title = title,
        fileName = "00000000-0000-0000-0000-000000000001.md",
        mimeType = "text/markdown",
        createdAt = 0L,
        sizeBytes = 10L,
        version = 1
    )

    @Test
    fun fileClaimedButNotSaved_returnsFail() {
        val check = ExpertTeamAcceptanceVerifier.verifyPackageAcceptance(
            pkg("weekly", "整理本周进展，生成周报并保存为周报.md"),
            successResult("weekly"),
            artifacts = emptyList()
        )
        assertEquals(AcceptanceVerdict.FAIL, check.verdict)
        assertTrue(check.reason.contains("周报.md"))
    }

    @Test
    fun fileClaimedAndSaved_returnsPass() {
        val check = ExpertTeamAcceptanceVerifier.verifyPackageAcceptance(
            pkg("weekly", "整理本周进展，生成周报并保存为周报.md"),
            successResult("weekly"),
            artifacts = listOf(artifact("周报"))
        )
        assertEquals(AcceptanceVerdict.PASS, check.verdict)
    }

    @Test
    fun noFileCriterion_returnsUnverifiable() {
        val check = ExpertTeamAcceptanceVerifier.verifyPackageAcceptance(
            pkg("copy", "文案通顺、无错别字、逻辑自洽"),
            successResult("copy"),
            artifacts = emptyList()
        )
        assertEquals(AcceptanceVerdict.UNVERIFIABLE, check.verdict)
    }

    @Test
    fun failedPackage_returnsFail() {
        val check = ExpertTeamAcceptanceVerifier.verifyPackageAcceptance(
            pkg("weekly", "生成周报并保存为周报.md"),
            ExpertWorkPackageResult("weekly", "研究员", "failed", error = "模型超时"),
            artifacts = listOf(artifact("周报"))
        )
        assertEquals(AcceptanceVerdict.FAIL, check.verdict)
        assertTrue(check.reason.contains("failed"))
    }

    @Test
    fun blockedPackage_returnsFail() {
        val check = ExpertTeamAcceptanceVerifier.verifyPackageAcceptance(
            pkg("review", "交叉检查并汇总"),
            ExpertWorkPackageResult("review", "审校官", "blocked", error = "依赖工作包未成功完成"),
            artifacts = emptyList()
        )
        assertEquals(AcceptanceVerdict.FAIL, check.verdict)
    }

    @Test
    fun missingResult_returnsFail() {
        val check = ExpertTeamAcceptanceVerifier.verifyPackageAcceptance(
            pkg("ghost", "生成周报并保存为周报.md"),
            result = null,
            artifacts = listOf(artifact("周报"))
        )
        assertEquals(AcceptanceVerdict.FAIL, check.verdict)
    }

    @Test
    fun extractExpectedFileNames_ignoresDates() {
        val names = ExpertTeamAcceptanceVerifier.extractExpectedFileNames(
            "在 2026.11.29 前交付终稿，文案通顺"
        )
        assertTrue(names.isEmpty())
        assertEquals(
            listOf("报告.pdf"),
            ExpertTeamAcceptanceVerifier.extractExpectedFileNames("整理数据，保存为报告.pdf")
        )
    }

    @Test
    fun quotedTitleWithoutExtension_countsWhenVerbPresent() {
        val check = ExpertTeamAcceptanceVerifier.verifyPackageAcceptance(
            pkg("news", "把整理结果保存为「行业资讯」"),
            successResult("news"),
            artifacts = listOf(artifact("行业资讯"))
        )
        assertEquals(AcceptanceVerdict.PASS, check.verdict)
    }

    @Test
    fun verifyAll_mapsEveryPackage() {
        val plan = ExpertProjectPlan(
            projectGoal = "完成一个可交付项目",
            packages = listOf(
                pkg("weekly", "生成周报并保存为周报.md"),
                pkg("copy", "文案通顺、无错别字")
            ),
            finalAcceptanceCriteria = "终稿完整"
        )
        val result = ExpertProjectExecutionResult(
            plan = plan,
            packageResults = listOf(successResult("weekly"), successResult("copy"))
        )
        val checks = ExpertTeamAcceptanceVerifier.verifyAll(plan, result, artifacts = emptyList())
        assertEquals(listOf("weekly", "copy"), checks.map { it.packageId })
        assertEquals(AcceptanceVerdict.FAIL, checks[0].verdict)
        assertEquals(AcceptanceVerdict.UNVERIFIABLE, checks[1].verdict)
    }

    @Test
    fun renderSection_statesHardFactAndPerPackageVerdicts() {
        val section = ExpertTeamAcceptanceVerifier.renderVerificationSection(
            listOf(
                PackageAcceptanceCheck("weekly", AcceptanceVerdict.FAIL, "验收标准要求产出「周报.md」，但产物库中没有对应文件"),
                PackageAcceptanceCheck("copy", AcceptanceVerdict.UNVERIFIABLE, "验收标准无可硬判的文件名")
            )
        )
        assertTrue(section.contains("程序化验收校验"))
        assertTrue(section.contains("weekly"))
        assertTrue(section.contains("不通过"))
        assertTrue(section.contains("标为不通过的工作包必须返工"))
        assertTrue(section.contains("不可推翻"))
        assertEquals("", ExpertTeamAcceptanceVerifier.renderVerificationSection(emptyList()))
    }
}
