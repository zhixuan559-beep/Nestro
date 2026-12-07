package app.nestro.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第十一轮第 2 项：不用视频模型时不许催配——只有真发起视频生成才提示配置。 */
class VideoSetupSilenceTest {
    @Test
    fun dailyChatNeverCountsAsVideoRequest() {
        assertFalse(isVideoGenerationRequest("帮我写一封邮件"))
        assertFalse(isVideoGenerationRequest("这个视频讲了什么，总结一下"))
        assertFalse(isVideoGenerationRequest("看看我素材库里那段视频"))
        assertFalse(isVideoGenerationRequest("generate a summary of this document"))
        assertFalse(isVideoGenerationRequest(""))
    }

    @Test
    fun realVideoGenerationCounts() {
        assertTrue(isVideoGenerationRequest("帮我生成一段猫在海边跑的视频"))
        assertTrue(isVideoGenerationRequest("文生视频：城市夜景"))
        assertTrue(isVideoGenerationRequest("做个短片宣传一下"))
        assertTrue(isVideoGenerationRequest("please generate a video of a cat"))
        assertTrue(isVideoGenerationRequest("视频模型怎么配置"))
    }
}
