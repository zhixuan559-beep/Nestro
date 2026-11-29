# Nestro 开发者文档

本文件是开发者文档的入口：架构说明、专家 / 技能 / MCP 的接入方式、数据与权限模型都在这里起步，细节见所指的专题文档。应用内「设置 › 关于 › 开发者文档」直达本文件。

## 一、架构

Nestro 是本机运行的 Android 智能助手：Jetpack Compose 界面 + 应用服务层 + 领域策略层 + 数据与平台适配层（Room、加密保管库、WorkManager、语音识别、无障碍服务、通知、SAF、网络传输）。

- 架构契约与依赖方向：[`architecture/overview.md`](architecture/overview.md)
- 当前代码地图（模块与文件落位）：[`CURRENT_CODE_MAP.md`](CURRENT_CODE_MAP.md)
- 19 个产品模块清单与范围：[`NESTRO_19_MODULES.md`](NESTRO_19_MODULES.md)
- 交互与动效规范：[`design/NESTRO_UI_DESIGN.md`](design/NESTRO_UI_DESIGN.md)、[`design/NESTRO_INTERACTION_MOTION.md`](design/NESTRO_INTERACTION_MOTION.md)

关键规矩：界面层只调应用服务、不直接碰加密、原始 HTTP、Room 查询策略或任务恢复规则；跨功能协作走应用服务或稳定的共享契约，不直接伸手进另一个功能模块的私有实现；密钥绝不进模型元数据、日志、备份或诊断串，只走加密保管库边界。

## 二、专家 / 技能 / MCP 接入

- **专家与专家团**：专家是可自定义头像、称呼、吉祥物的独立会话身份；专家团由多位专家组成，干活时按计划清单分工执行。专题文档：[`EXPERT_TEAM_AUTONOMOUS_PROJECTS_AND_PLUGIN_FACTORY.md`](EXPERT_TEAM_AUTONOMOUS_PROJECTS_AND_PLUGIN_FACTORY.md)
- **技能（Skill）**：技能是可创建、可开关、可打包分发的本地能力单元，带权限声明与签名校验；用户一句话即可自创技能，见应用内「技能」入口。技能的解析、依赖策略与打包格式见 `app/src/main/java/app/nestro/data/` 下的 `SkillBundleParser`、`SkillDependencyRuntimePolicy`、`GeneratedPluginFactory` 相关实现。
- **MCP / 插件接入**：MCP 工具中心在应用内「已连接的服务」页面接入外部工具服务。实现入口：`app/src/main/java/app/nestro/mcp/McpToolCenter.kt`（端点策略与工具权限策略）、`McpToolCenterPage.kt`（接入界面）、`McpClientPool.kt` / `McpStreamableHttpClient.kt`（客户端）。外部写入类工具默认按外部写入权限管控，参数先校验再执行。
- **第三方模型**：模型与 Key 由用户自备自填，见 [`THIRD_PARTY_MODELS.md`](THIRD_PARTY_MODELS.md)；模型注册与请求构造在 `app/src/main/java/app/nestro/model/`。

## 三、数据与权限模型

- **数据归属**：会话、记忆、知识库默认保存在本机私有存储；不设账号体系，不上传对话内容到任何自营后台。备份只走本地导出/恢复，API Key 不进备份，迁移设备后需重新配置。
- **密钥保护**：API Key 由当前设备的 Android Keystore 保护，不写入备份、不进日志。
- **权限边界**：自动操作手机（虚拟屏 / 无障碍）、发送消息、调用第三方服务等设备外动作，都要用户明确授权；项目资源有读写范围管控，跨项目操作先校验权限再执行。
- **二次开发与授权**：署名（注明「基于 Nestro 二次开发」并保留原作者信息与本条款）+ 非商用；商用须先通过反馈邮箱取得书面授权。完整条款见应用内「设置 › 关于 › 三、二次开发与授权」。

## 四、意见反馈

用得不顺手、想要新功能、发现问题，都写信告诉我们：adrian-muse-2112@muse.ai（来信由团队逐封阅读，重要反馈会直接进入开发排期）。
