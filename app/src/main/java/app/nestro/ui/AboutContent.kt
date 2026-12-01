package app.nestro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 改版第 g 步：设置 › 关于页（文案照 ~/workspace/nestro-finish/关于页文案-2026-11-28.md 原样进，
 * Adrian 2026-11-28 定版）。四节：免责声明、开发者文档、二次开发与授权、意见反馈。
 * 开发者文档本体在仓库 docs 目录（docs/DEVELOPER_GUIDE.md 为入口），应用内此条直达；
 * 反馈走系统邮件应用发到 adrian-muse-2112@muse.ai。
 */
object AboutContent {
    const val FEEDBACK_EMAIL = "adrian-muse-2112@muse.ai"
    const val DEVELOPER_DOCS_URL =
        "https://github.com/zhixuan559-beep/Nestro/blob/main/docs/DEVELOPER_GUIDE.md"

    const val DISCLAIMER_INTRO =
        "Nestro 是一款在本机运行的智能助手工具，需要您自备并填写自己的模型服务 Key 才能使用，相关费用由您与模型服务商之间结算，与本软件无关。"

    val disclaimerItems = listOf(
        "本软件按「现状」提供，不对适用性、稳定性与结果准确性作任何明示或默示担保。AI 生成的内容仅供参考，不能替代专业意见；涉及法律、医疗、财务等事项，请咨询有资质的专业人士。",
        "Agent、技能与自动化任务均由使用者自行创建与配置。因您配置的任务、授权的操作（包括但不限于自动操作手机、发送消息、调用第三方服务）所产生的后果，由您自行承担。",
        "请勿在未获授权的设备或账号上使用本软件；请遵守您所在地区的法律法规以及各第三方服务的用户协议。",
        "本软件在本机处理与保存数据，不设账号体系、不上传您的对话内容至我们的服务器。卸载或清除数据后无法恢复，请自行备份重要内容。",
        "第三方模型、服务与素材的权利归其各自权利人所有；本软件与之不存在代理或背书关系。"
    )

    const val DEVELOPER_DOCS_INTRO =
        "架构说明、Agent / 技能 / MCP 的接入方式、数据与权限模型，都在开发者文档里。"

    const val DEVELOPER_DOCS_NOTE = "文档本体随版本发布在代码仓库 docs 目录，应用内此条直达。"

    const val LICENSE_INTRO = "Nestro 欢迎在遵守以下条件的前提下进行学习与二次开发："

    val licenseItems = listOf(
        "署名：二次开发成果必须在显著位置注明「基于 Nestro 二次开发」并保留原作者信息与本条款。",
        "非商用：不得将本软件或其二次开发成果用于任何商业用途，包括但不限于销售、付费分发、内置付费服务、广告变现与企业内部经营性使用。",
        "不得去除或篡改软件内的版权与授权声明。",
        "商业使用需求请先通过下方反馈邮箱联系取得书面授权。"
    )

    const val FEEDBACK_INTRO = "用得不顺手、想要新功能、发现问题，都写信告诉我们："
    const val FEEDBACK_NOTE = "来信由群聊逐封阅读，重要反馈会直接进入开发排期。"
}

@Composable
fun AboutPage(
    onOpenDeveloperDocs: () -> Unit,
    onSendFeedback: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("关于", color = Ink, style = MaterialTheme.typography.titleMedium)
        Surface(color = Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("一、免责声明", color = Ink, style = MaterialTheme.typography.titleMedium)
                Text(AboutContent.DISCLAIMER_INTRO, color = Muted, style = MaterialTheme.typography.bodySmall)
                AboutContent.disclaimerItems.forEachIndexed { index, item ->
                    Text("${index + 1}. $item", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Surface(color = Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("二、开发者文档", color = Ink, style = MaterialTheme.typography.titleMedium)
                Text(AboutContent.DEVELOPER_DOCS_INTRO, color = Muted, style = MaterialTheme.typography.bodySmall)
                Text(AboutContent.DEVELOPER_DOCS_NOTE, color = Muted, style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = onOpenDeveloperDocs,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                ) { Text("打开开发者文档") }
            }
        }
        Surface(color = Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("三、二次开发与授权", color = Ink, style = MaterialTheme.typography.titleMedium)
                Text(AboutContent.LICENSE_INTRO, color = Muted, style = MaterialTheme.typography.bodySmall)
                AboutContent.licenseItems.forEachIndexed { index, item ->
                    Text("${index + 1}. $item", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Surface(color = Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("四、意见反馈", color = Ink, style = MaterialTheme.typography.titleMedium)
                Text(AboutContent.FEEDBACK_INTRO, color = Muted, style = MaterialTheme.typography.bodySmall)
                Text("反馈邮箱：${AboutContent.FEEDBACK_EMAIL}", color = Ink, style = MaterialTheme.typography.bodySmall)
                Text(AboutContent.FEEDBACK_NOTE, color = Muted, style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = onSendFeedback,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Bg)
                ) { Text("写信反馈") }
            }
        }
    }
}
