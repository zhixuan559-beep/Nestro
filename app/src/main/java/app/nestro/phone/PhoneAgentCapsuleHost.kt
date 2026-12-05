package app.nestro.phone

import android.content.Context
import app.nestro.NestroApplication

/**
 * 第 6 轮：悬浮胶囊的宿主（原先挂在 PhoneAgentService 无障碍服务上）。
 * 胶囊是任务进度提示：执行开始时出现、结束时收起、需要用户接手时变色。
 * 未初始化（单测）或未授予悬浮窗权限时所有调用都是空操作，绝不抛异常。
 */
object PhoneAgentCapsuleHost {
    @Volatile private var appContext: Context? = null
    private var capsule: PhoneAgentCapsule? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 任务开始执行时显示胶囊；服务未连接时调用方用伴生方法，内部判空。 */
    fun showCapsuleFor(label: String) {
        runCatching {
            capsule()?.show(label)
            attachCapsuleFrameSource()
        }
    }

    /** 任务状态变化时刷新胶囊文案；需要用户接手时圆点变色提醒。 */
    fun updateCapsuleFor(label: String, needsUser: Boolean) {
        runCatching { capsule()?.update(label, needsUser) }
    }

    fun hideCapsule() {
        runCatching { capsule()?.hide() }
    }

    private fun capsule(): PhoneAgentCapsule? {
        val ctx = appContext ?: return null
        return capsule ?: PhoneAgentCapsule(ctx).also { capsule = it }
    }

    /**
     * 胶囊接上当前虚拟会话的 10fps 帧流：执行全程实时显示虚拟屏画面。
     * 无虚拟会话时帧源为 null，胶囊退回纯文案；会话中途被重建时，旧流吐 null 清图，
     * 下次任务开始重新挂——胶囊本来就随任务起落，不跨任务复用。
     */
    private fun attachCapsuleFrameSource() {
        val ctx = appContext ?: return
        val session = (ctx as? NestroApplication)
            ?.mikaVirtualDisplayController?.currentSession()
        val display = session?.display
        capsule()?.attachFrameSource(
            frames = session?.frames,
            isFrameStale = { display?.isFrameStale() ?: false },
            hasReceivedFrame = { (display?.lastFrameReceivedAtMillis() ?: 0L) > 0L },
        )
    }
}
