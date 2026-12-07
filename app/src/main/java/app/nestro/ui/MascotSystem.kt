package app.nestro.ui

import android.content.SharedPreferences
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nestro.R
import app.nestro.data.ExpertProfile
import app.nestro.data.ExpertProfileCodec
import kotlin.math.PI
import kotlin.math.sin

/**
 * 改版第 f 步：虚拟形象系统（学 Meta Muse 的玩法，本地分层动画实现，不上云端视频生成模型、不上真 3D 引擎）。
 * 旗舰是毛绒拟真 3D 卡皮巴拉；红线：绝不使用婉儿的形象/脸做产品虚拟形象。
 * 主场是聊天顶栏正中的头像位（圆形框）；聊天旁小窗与视频全屏是同一吉祥物的放大模式，三处状态一致。
 * 内置形象按状态选图（聆听/干活有专属姿态图）；用户上传的造型图享受同套整体状态动作。
 * 分层脸部动画（眨眼/嘴动）只在常态卡皮巴拉图上叠加眼皮与嘴部椭圆，眼/嘴位置按原图量出；
 * 聆听/干活姿态图构图不同、用户上传图位置未知，都只享受整体动作，不叠加脸部层。
 */

/** 吉祥物状态：常态待机静止（第九轮：待机不动，只在状态变化时动）、聆听、思考、干活、说话、完成开心、闲置打盹。 */
enum class MascotState(val label: String) {
    Idle("待机中"),
    Listening("聆听中"),
    Thinking("思考中"),
    Working("干活中"),
    Speaking("说话中"),
    Happy("开心中"),
    Dozing("打盹中"),
}

/**
 * 虚拟形象 › 显示大小（设计图 13，只列文字选项，不放图或名字预览）。
 * 小=现在顶栏这么大；中=默认；大=半个小窗；最大=顶栏下方大窗；关闭=顶栏中间彻底空。
 */
enum class MascotDisplaySize(
    val key: String,
    val title: String,
    val description: String,
    val avatarSize: Dp?,
) {
    Small("small", "小", "就是现在顶栏这么大，安安静静", 44.dp),
    Medium("medium", "中", "看得清表情，也不抢地方（默认）", 56.dp),
    Large("large", "大", "半个小窗，动作都看得见", 96.dp),
    Max("max", "最大", "像聊天旁小窗那么大，住在顶栏下方", null),
    Off("off", "关闭", "顶栏中间什么都不显示，只留左右两个按钮", null);

    companion object {
        fun fromStored(raw: String?): MascotDisplaySize =
            values().firstOrNull { it.key == raw } ?: Medium
    }
}

const val MASCOT_SIZE_PREF_KEY = "mascot_display_size_v1"
const val MASCOT_CUSTOM_PATH_PREF_KEY = "mascot_custom_image_path_v1"
const val MASCOT_CUSTOM_FILE_NAME = "mascot_custom.jpg"

fun loadMascotDisplaySize(prefs: SharedPreferences): MascotDisplaySize =
    MascotDisplaySize.fromStored(prefs.getString(MASCOT_SIZE_PREF_KEY, null))

fun saveMascotDisplaySize(prefs: SharedPreferences, size: MascotDisplaySize) {
    prefs.edit().putString(MASCOT_SIZE_PREF_KEY, size.key).apply()
}

fun loadCustomMascotPath(prefs: SharedPreferences): String? =
    prefs.getString(MASCOT_CUSTOM_PATH_PREF_KEY, null)?.takeIf { it.isNotBlank() }

fun saveCustomMascotPath(prefs: SharedPreferences, path: String?) {
    if (path.isNullOrBlank()) prefs.edit().remove(MASCOT_CUSTOM_PATH_PREF_KEY).apply()
    else prefs.edit().putString(MASCOT_CUSTOM_PATH_PREF_KEY, path).apply()
}

/**
 * 第十轮第 3 项：主助手与自建 Agent 同构——主助手的单 Agent 设置（头像、吉祥物形象与大小、
 * 造型图、该 Agent 的模型等）存同一套 ExpertProfile 结构，只是单独一个保留 id 的等价记录，
 * 不混进 experts 名单。首次读时把旧全局偏好（大小/造型图）迁进来，旧键保留不删；
 * 之后每次保存都把大小/造型图镜像回旧键，防回退丢设置。
 */
const val MAIN_ASSISTANT_PROFILE_PREF_KEY = "main_assistant_profile_v1"
const val MAIN_ASSISTANT_PROFILE_ID = "__main_assistant__"

fun loadMainAssistantProfile(prefs: SharedPreferences): ExpertProfile {
    val stored = ExpertProfileCodec.decode(prefs.getString(MAIN_ASSISTANT_PROFILE_PREF_KEY, "") ?: "")
    stored[MAIN_ASSISTANT_PROFILE_ID]?.let { return it }
    val migrated = ExpertProfile(
        mascotSize = loadMascotDisplaySize(prefs).key,
        customMascotPath = loadCustomMascotPath(prefs).orEmpty()
    )
    saveMainAssistantProfile(prefs, migrated)
    return migrated
}

fun saveMainAssistantProfile(prefs: SharedPreferences, profile: ExpertProfile) {
    prefs.edit()
        .putString(MAIN_ASSISTANT_PROFILE_PREF_KEY, ExpertProfileCodec.encode(mapOf(MAIN_ASSISTANT_PROFILE_ID to profile)))
        .apply()
    // 镜像回旧全局键：旧版本回退时大小/造型图仍在。
    saveMascotDisplaySize(prefs, MascotDisplaySize.fromStored(profile.mascotSize.ifBlank { null }))
    saveCustomMascotPath(prefs, profile.customMascotPath.ifBlank { null })
}

/** 读用户上传的造型图（内部存储文件）；读不到返回 null，调用方回落到内置卡皮巴拉。 */
fun loadCustomMascotBitmap(path: String?): ImageBitmap? {
    if (path.isNullOrBlank()) return null
    return runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
}

/**
 * 顶栏吉祥物状态推导（纯函数，便于单测）。
 * 优先级：完成开心 > 用户输入聆听 > 计划执行干活 > 忙碌思考 > 久置打盹 > 待机。
 */
fun deriveMascotState(
    userTyping: Boolean,
    busy: Boolean,
    hasPlan: Boolean,
    idleSeconds: Long,
    celebrating: Boolean,
): MascotState = when {
    celebrating -> MascotState.Happy
    userTyping -> MascotState.Listening
    busy && hasPlan -> MascotState.Working
    busy -> MascotState.Thinking
    idleSeconds >= 90 -> MascotState.Dozing
    else -> MascotState.Idle
}

/** 内置卡皮巴拉按状态选图：聆听与干活有专属姿态图，其余状态共用常态图＋整体动作。 */
fun mascotImageRes(state: MascotState): Int = when (state) {
    MascotState.Listening -> R.drawable.mascot_capybara_listen
    MascotState.Working -> R.drawable.mascot_capybara_work
    else -> R.drawable.mascot_capybara
}

/**
 * 第十一轮第 8 项：通话页吉祥物状态与真实音频绑定（纯函数，便于单测）。
 * 此前通话一接通就恒为 Speaking——用户说话时它也在「说话」，是假动。
 * 现在：连接中思考、未接通待机、它出声（播放电平）才张嘴说话、
 * 用户出声（麦克风电平且未静音）它聆听、都没出声时通话中待听。
 */
fun deriveCallMascotState(
    connected: Boolean,
    connecting: Boolean,
    userSpeaking: Boolean,
    assistantSpeaking: Boolean,
    muted: Boolean,
): MascotState = when {
    connecting -> MascotState.Thinking
    !connected -> MascotState.Idle
    assistantSpeaking -> MascotState.Speaking
    userSpeaking && !muted -> MascotState.Listening
    else -> MascotState.Listening
}

/**
 * 第十一轮第 8 项：状态手势（纯函数，phase 为 0..1 循环相位）。
 * Speaking 摆头带手势感、Listening 点头、Working/Thinking 查资料式慢摆；
 * Idle/Dozing/Happy 无手势——待机静止定版不回退。
 */
fun mascotGestureRotation(state: MascotState, phase: Float): Float {
    val wave = sin(2.0 * PI * phase.coerceIn(0f, 1f)).toFloat()
    return when (state) {
        MascotState.Speaking -> wave * 2.5f
        MascotState.Listening -> wave * 1.2f
        MascotState.Working, MascotState.Thinking -> wave * 1.8f
        else -> 0f
    }
}

/** 手势上下浮动（dp）：Speaking 说话起伏、Listening 点头下压、干活小幅顿挫。 */
fun mascotGestureBobDp(state: MascotState, phase: Float): Float {
    val wave = sin(2.0 * PI * phase.coerceIn(0f, 1f)).toFloat()
    return when (state) {
        MascotState.Speaking -> wave * 1.2f
        MascotState.Listening -> (if (wave > 0f) wave else 0f) * 1.5f
        MascotState.Working, MascotState.Thinking -> wave * 0.7f
        else -> 0f
    }
}

/**
 * 分层脸部动画的纯函数（便于单测），时间一律取自组合开始后的毫秒数。
 * 眨眼：3.4 秒一个周期，闭合约 390ms（90ms 闭＋210ms 闭合保持＋90ms 睁），其余时间全睁。
 * （2026-11-30 第三轮：闭合保持 90ms→210ms——真机上 270ms 的眨眼在 56dp 头像上几乎看不见，
 * 延长闭眼时间是让眨眼肉眼可辨的最直接办法。）
 */
const val BLINK_CYCLE_MILLIS = 3400L
const val BLINK_CLOSE_START_MILLIS = 3000L
const val BLINK_CLOSED_START_MILLIS = 3090L
const val BLINK_OPEN_START_MILLIS = 3300L
const val BLINK_OPEN_END_MILLIS = 3390L

/** 眨眼张开度：1f 全睁、0f 全闭。
 * （第五轮第 8 项：闭合/睁开两段斜坡改平滑缓动 smoothstep——线性斜坡看着像机械快门；
 * smoothstep 在中点仍为 0.5、端点仍为 0/1，现有单测断言不受影响。） */
fun blinkOpenness(elapsedMillis: Long): Float {
    val t = ((elapsedMillis % BLINK_CYCLE_MILLIS) + BLINK_CYCLE_MILLIS) % BLINK_CYCLE_MILLIS
    return when {
        t < BLINK_CLOSE_START_MILLIS -> 1f
        t < BLINK_CLOSED_START_MILLIS ->
            1f - smoothstep((t - BLINK_CLOSE_START_MILLIS).toFloat() / (BLINK_CLOSED_START_MILLIS - BLINK_CLOSE_START_MILLIS))
        t < BLINK_OPEN_START_MILLIS -> 0f
        t < BLINK_OPEN_END_MILLIS ->
            smoothstep((t - BLINK_OPEN_START_MILLIS).toFloat() / (BLINK_OPEN_END_MILLIS - BLINK_OPEN_START_MILLIS))
        else -> 1f
    }
}

/** 平滑缓动：f 在 [0, 1] 内，返回 3f²−2f³；端点与中点与线性一致，两头慢中间快。 */
internal fun smoothstep(f: Float): Float {
    val clamped = f.coerceIn(0f, 1f)
    return clamped * clamped * (3f - 2f * clamped)
}

/** 说话嘴动周期：约 260ms 一张一合（近似音节节奏）。 */
const val MOUTH_CYCLE_MILLIS = 260L

/** 嘴张开度：0f 闭合、1f 张到最大；只在说话态取用。 */
fun mouthOpenness(elapsedMillis: Long): Float {
    val phase = 2.0 * PI * (elapsedMillis % MOUTH_CYCLE_MILLIS).toDouble() / MOUTH_CYCLE_MILLIS
    return (0.5 + 0.5 * sin(phase)).toFloat()
}

/**
 * 分层脸部动画只在内置常态卡皮巴拉图上做：眼/嘴位置是按这张图量出来的
 * （图左眼约 x 0.38 / y 0.25，图右眼约 x 0.62 / y 0.23，嘴约 x 0.51 / y 0.43）。
 * 聆听/干活姿态图构图不同、用户上传图位置未知，都只享受整体动作，不叠加脸部层。
 */
fun faceOverlaysVisible(state: MascotState, hasCustomImage: Boolean): Boolean =
    !hasCustomImage && mascotImageRes(state) == R.drawable.mascot_capybara

/** 脸部特征在正方形原图里的位置：中心 x / 顶部 y / 宽 / 高（均为占边长的比例）。 */
private data class FaceFeature(val centerXFrac: Float, val topYFrac: Float, val widthFrac: Float, val heightFrac: Float)

// 眼睛：眼高约 8%，眼皮从眼顶向下盖住眼睛。
// （2026-11-30 第三轮：眼皮宽 0.075→0.09——56dp 头像上 4.2dp 的眼皮闪 270ms 看不见，加宽加久才看得见。）
private val LEFT_EYE = FaceFeature(0.380f, 0.205f, 0.090f, 0.085f)
private val RIGHT_EYE = FaceFeature(0.615f, 0.185f, 0.090f, 0.085f)
// 嘴：鼻下小嘴，宽约 7%；闭合时只是一条细线，张开最大约 5% 高。
// （2026-11-30 第三轮：嘴宽 0.055→0.07、高 0.032→0.05——说话嘴动在小头像上也要看得见。）
private val MOUTH = FaceFeature(0.510f, 0.425f, 0.070f, 0.050f)
private const val MOUTH_CLOSED_HEIGHT_FRAC = 0.006f
// 眼周皮毛色（眼皮）与嘴内色：按常态图取色。
private val EYELID_COLOR = Color(0xFFC89A63)
private val MOUTH_COLOR = Color(0xFF4A2C20)

/** 状态驱动的整体动作参数：呼吸缩放、倾斜、透明度；三处（顶栏/小窗/全屏）共用同一套。 */
internal data class MascotMotion(
    val scale: Float,
    val rotation: Float,
    val alpha: Float,
    /** 上下浮动（像素，呼吸同频）：常态看得见的起伏，animated=false 时为 0；
     * 干活态另叠加敲键盘的短促下压（见 rememberMascotMotion）。 */
    val translationY: Float = 0f,
    /** 常态慢摇头（度）：只在 Idle 启用，animated=false 或非 Idle 时为 0。 */
    val sway: Float = 0f,
)

@Composable
internal fun rememberMascotMotion(state: MascotState, animated: Boolean): MascotMotion {
    // 呼吸：常态 2.4 秒一呼，打盹放慢到 4 秒；说话嘴动改走分层脸部动画
    // （MascotFaceOverlays 的嘴部椭圆），不再用整图快速脉冲冒充嘴动。
    // （2026-11-30 第三轮：呼吸幅度 1.03→1.07 并加上下浮动与常态慢摇头——
    // 真机根因：动画一直在跑，但 3% 缩放（56dp 头像上约 1.7dp）在真机上肉眼不可见，
    // 常态除呼吸外没有任何可见动作；幅度与浮动必须做到一眼看得出在动。）
    val density = LocalDensity.current
    val bobPx = with(density) { 2.dp.toPx() }
    val breathTransition = rememberInfiniteTransition(label = "mascot-breath")
    val breathScale by breathTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (state == MascotState.Dozing) 4000 else 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-breath-scale",
    )
    // 上下浮动与呼吸同频同相：吸气时整体上浮 2dp。
    val bobPhase by breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (state == MascotState.Dozing) 4000 else 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-breath-bob",
    )
    // 常态慢摇头：约 5.2 秒左右一摆，只在 Idle 幅度最大（±3°）；
    // （第五轮第 8 项：头部细微跟随——聆听/思考/说话/开心态也带 ±1.5° 的慢摆，
    // 让头跟着呼吸走，不只待机态有动作；干活态由敲键盘节奏接管，打盹态不动。）
    val swayPhase by breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(5200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-idle-sway",
    )
    // 敲键盘节奏（第五轮第 8 项）：只在干活态启用——两路不同频率的短促起伏叠加
    // （170ms 快敲＋260ms 慢敲），避免节拍器式均匀感；下压约 1.5dp，模拟按键的顿挫。
    val typingPx = with(density) { 1.5.dp.toPx() }
    val typingFast by breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(170, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-typing-fast",
    )
    val typingSlow by breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(260, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-typing-slow",
    )
    // 状态切换改弹簧缓动（第五轮第 8 项）：tween 到目标值就停看着像跳变；
    // 弹簧带一点过冲再回稳，倾斜/弹跳/变暗的切换才像活物转身，不僵硬。
    val motionSpring = spring<Float>(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)
    val rotation by animateFloatAsState(
        targetValue = when (state) {
            MascotState.Thinking -> -8f
            MascotState.Listening -> 6f
            else -> 0f
        },
        animationSpec = motionSpring,
        label = "mascot-tilt",
    )
    val stateScale by animateFloatAsState(
        targetValue = if (state == MascotState.Happy) 1.08f else 1f,
        animationSpec = motionSpring,
        label = "mascot-bounce",
    )
    val alpha by animateFloatAsState(
        targetValue = if (state == MascotState.Dozing) 0.72f else 1f,
        animationSpec = motionSpring,
        label = "mascot-doze",
    )
    // （第九轮第 3 项：常态待机静止不动——呼吸缩放、上下浮动、慢摇头、敲键盘、
    // 眨眼都只在非待机态跑；Idle 时不读无限过渡的值（不读就不触发重组），
    // 画面逐帧完全相同。状态切换的弹簧（倾斜/弹跳/变暗）仍保留，
    // Idle 的目标值本就是静止值（0/1/1），不会因此动起来。）
    // 第十一轮第 8 项：手势相位（900ms 一循环）；still 时不读，保证待机逐帧静止。
    val gesturePhaseState = breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "mascot-gesture-phase",
    )
    val still = !animated || state == MascotState.Idle
    val gesturePhase = if (still) 0f else gesturePhaseState.value
    val scale = (if (still) 1f else breathScale) *
        (if (animated) stateScale else 1f)
    val swayAmplitude = when (state) {
        MascotState.Idle -> 3f
        MascotState.Listening, MascotState.Thinking, MascotState.Speaking, MascotState.Happy -> 1.5f
        else -> 0f
    }
    return MascotMotion(
        scale = scale,
        rotation = if (animated) rotation + mascotGestureRotation(state, gesturePhase) else 0f,
        alpha = if (animated) alpha else 1f,
        translationY = if (still) 0f else {
            -bobPhase * bobPx +
                mascotGestureBobDp(state, gesturePhase) * with(density) { 1.dp.toPx() } +
                if (state == MascotState.Working) (0.65f * typingFast + 0.35f * typingSlow) * typingPx else 0f
        },
        sway = if (still) 0f else (swayPhase * 2f - 1f) * swayAmplitude,
    )
}

/**
 * 眨眼/嘴动的时间相位（0f–1f 一个周期）：走 rememberInfiniteTransition，
 * 不再用逐帧写 state 的时钟。逐帧时钟（LaunchedEffect + withFrameNanos 每帧
 * 改 state）会让组合永不空闲，仪器测试的 Compose 空闲等待全部超时
 * （#1849：27 项 ComposeNotIdleException / IdlingResourceTimeoutException，
 * 日志称“most likely infinite re-compositions”）。无限过渡动画是 Compose
 * 测试空闲判定豁免的长效动画，与呼吸过渡同款——#1846 全绿时呼吸过渡已在
 * 顶栏跑着，27 项失败全是第 ③ 步新加逐帧时钟之后才出现的。
 * 过渡无条件创建；animated=false 时不读它的值、不触发重组，相位固定为 0
 * （全睁、嘴闭），抽屉小头像等静态处不花帧开销。
 */
@Composable
private fun rememberMascotFacePhase(animated: Boolean): Pair<Float, Float> {
    val transition = rememberInfiniteTransition(label = "mascot-face")
    val blinkState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(BLINK_CYCLE_MILLIS.toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "mascot-blink-phase",
    )
    val mouthState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(MOUTH_CYCLE_MILLIS.toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "mascot-mouth-phase",
    )
    return if (animated) blinkState.value to mouthState.value else 0f to 0f
}

/**
 * 分层脸部动画：眨眼（眼皮盖住眼睛）＋说话嘴动（嘴部椭圆张合）。
 * 放在与图片同一整体动作容器内，随呼吸/倾斜一起动；打盹时眼睛几乎闭合（留一条缝）。
 * 位置按正方形原图比例换算：ContentScale.Crop 下显示边取盒子较长边，
 * 居中裁剪的偏移据此算出，方形头像与视频大窗都适用。
 */
@Composable
internal fun MascotFaceOverlays(
    state: MascotState,
    animated: Boolean,
    hasCustomImage: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!faceOverlaysVisible(state, hasCustomImage)) return
    // （第九轮第 3 项：待机态不眨眼。animated=false 时 rememberMascotFacePhase
    // 不读过渡值、相位恒为 0（眼睛全睁），这里把 Idle 也当作不读——
    // 眨眼周期 3.4s 内画面逐帧相同，待机才算真的静止。）
    val (blinkPhase, mouthPhase) = rememberMascotFacePhase(animated && state != MascotState.Idle)
    val openness = if (state == MascotState.Dozing) 0.12f else
        blinkOpenness((blinkPhase * BLINK_CYCLE_MILLIS).toLong())
    val mouth = if (state == MascotState.Speaking) mouthOpenness((mouthPhase * MOUTH_CYCLE_MILLIS).toLong()) else 0f
    BoxWithConstraints(modifier) {
        val shown = maxOf(maxWidth, maxHeight)
        val offsetX = (maxWidth - shown) / 2
        val offsetY = (maxHeight - shown) / 2
        // 眼皮：从眼顶向下盖，睁眼时高度为 0 不可见。
        listOf(LEFT_EYE, RIGHT_EYE).forEach { eye ->
            val lidHeight = shown * eye.heightFrac * (1f - openness)
            if (lidHeight > 0.5.dp) {
                Box(
                    Modifier
                        .offset(
                            x = offsetX + shown * (eye.centerXFrac - eye.widthFrac / 2),
                            y = offsetY + shown * eye.topYFrac,
                        )
                        .size(width = shown * eye.widthFrac, height = lidHeight)
                        .background(EYELID_COLOR, RoundedCornerShape(50)),
                )
            }
        }
        // 嘴：只在说话时画张合椭圆；其余状态用原图的嘴。
        if (state == MascotState.Speaking) {
            val mouthHeight = shown * (MOUTH_CLOSED_HEIGHT_FRAC + (MOUTH.heightFrac - MOUTH_CLOSED_HEIGHT_FRAC) * mouth)
            Box(
                Modifier
                    .offset(
                        x = offsetX + shown * (MOUTH.centerXFrac - MOUTH.widthFrac / 2),
                        y = offsetY + shown * (MOUTH.topYFrac + MOUTH.heightFrac / 2) - mouthHeight / 2,
                    )
                    .size(width = shown * MOUTH.widthFrac, height = mouthHeight)
                    .background(MOUTH_COLOR, RoundedCornerShape(50)),
            )
        }
    }
}

/**
 * 视频全屏用的吉祥物大图（去框）：与顶栏头像同一状态、同一张图，只是放大模式。
 * 用户小窗互换后也用它显示吉祥物。
 */
@Composable
internal fun MascotFullscreenImage(
    state: MascotState,
    customImage: ImageBitmap?,
    modifier: Modifier = Modifier,
    contentDescription: String? = "虚拟形象",
    contentScale: ContentScale = ContentScale.Crop,
) {
    val motion = rememberMascotMotion(state, animated = true)
    // 图片与分层脸部动画同在一个整体动作容器里，随呼吸/倾斜一起动。
    Box(
        modifier.then(
            Modifier.graphicsLayer(
                scaleX = motion.scale,
                scaleY = motion.scale,
                rotationZ = motion.rotation + motion.sway,
                translationY = motion.translationY,
                alpha = motion.alpha,
            )
        )
    ) {
        if (customImage != null) {
            Image(
                customImage,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        } else {
            // 状态换姿态图时淡入淡出（第五轮第 8 项）：直接换图会跳变；
            // Crossfade 300ms 让聆听/干活姿态图与常态图之间平滑过渡。
            Crossfade(
                targetState = mascotImageRes(state),
                animationSpec = tween(300, easing = FastOutSlowInEasing),
                label = "mascot-pose-crossfade",
            ) { res ->
                Image(
                    painterResource(res),
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = contentScale,
                )
            }
        }
        MascotFaceOverlays(
            state = state,
            animated = true,
            hasCustomImage = customImage != null,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
