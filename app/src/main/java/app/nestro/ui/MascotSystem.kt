package app.nestro.ui

import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.util.LruCache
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nestro.R
import app.nestro.data.ExpertProfile
import app.nestro.data.ExpertProfileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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

private val customMascotBitmapCache = LruCache<String, ImageBitmap>(8)

private fun customMascotCacheKey(path: String, maxDimensionPx: Int): String {
    val modified = runCatching { File(path).lastModified() }.getOrDefault(0L)
    return "$path@$modified@$maxDimensionPx"
}

internal fun invalidateCustomMascotCache(path: String) {
    val prefix = "$path@"
    customMascotBitmapCache.snapshot().keys
        .filter { it.startsWith(prefix) }
        .forEach { customMascotBitmapCache.remove(it) }
}

/** 读用户上传的造型图（内部存储文件），按目标尺寸下采样并缓存；读不到返回 null，调用方回落到内置卡皮巴拉。 */
fun loadCustomMascotBitmap(path: String?, maxDimensionPx: Int = 512): ImageBitmap? {
    if (path.isNullOrBlank()) return null
    val key = customMascotCacheKey(path, maxDimensionPx)
    customMascotBitmapCache.get(key)?.let { return it }
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / sampleSize > maxDimensionPx * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeFile(path, decodeOpts)?.asImageBitmap()?.also { bmp ->
            customMascotBitmapCache.put(key, bmp)
        }
    }.getOrNull()
}

/** 异步加载并缓存自定义造型图：命中内存缓存立即返回，未命中切到 Dispatchers.IO 解码，避免主线程卡顿。 */
@Composable
internal fun rememberCustomMascotBitmap(path: String?, maxDimensionPx: Int = 512): ImageBitmap? {
    val normalized = path?.takeIf { it.isNotBlank() }
    val cached = remember(normalized, maxDimensionPx) {
        normalized?.let { customMascotBitmapCache.get(customMascotCacheKey(it, maxDimensionPx)) }
    }
    // 不用 produceState：其 lint 检测器不认 value = when{...} 赋值（#2212/#2213 两轮同红），
    // 改 remember+LaunchedEffect 语义等价：命中缓存立即显示，未命中 IO 解码后回填。
    var bitmap by remember(normalized, maxDimensionPx) { mutableStateOf(cached) }
    LaunchedEffect(normalized, maxDimensionPx) {
        bitmap = when {
            normalized == null -> null
            cached != null -> cached
            else -> withContext(Dispatchers.IO) {
                loadCustomMascotBitmap(normalized, maxDimensionPx)
            }
        }
    }
    return bitmap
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

/**
 * 延迟到 graphicsLayer 绘制阶段才读取的动作状态句柄。
 * 这样无限动画 tick 不在组合阶段读 .value，动画期间 0 次重组、0 次布局测量；
 * 且 animated=false（如抽屉列表）不创建任何动画过渡。
 */
@Immutable
internal class MascotMotionState(
    val breathScale: State<Float>,
    val bobPhase: State<Float>,
    val swayPhase: State<Float>,
    val typingFast: State<Float>,
    val typingSlow: State<Float>,
    val rotation: State<Float>,
    val stateScale: State<Float>,
    val alpha: State<Float>,
    val gesturePhase: State<Float>,
)

private val ZERO_STATE: State<Float> = mutableFloatStateOf(0f)
private val ONE_STATE: State<Float> = mutableFloatStateOf(1f)
private val STATIC_MASCOT_MOTION_STATE = MascotMotionState(
    breathScale = ONE_STATE,
    bobPhase = ZERO_STATE,
    swayPhase = ZERO_STATE,
    typingFast = ZERO_STATE,
    typingSlow = ZERO_STATE,
    rotation = ZERO_STATE,
    stateScale = ONE_STATE,
    alpha = ONE_STATE,
    gesturePhase = ZERO_STATE,
)

@Composable
internal fun rememberMascotMotionState(state: MascotState, animated: Boolean): MascotMotionState {
    if (!animated) return STATIC_MASCOT_MOTION_STATE
    val breathTransition = rememberInfiniteTransition(label = "mascot-breath")
    val breathDuration = if (state == MascotState.Dozing) 4000 else 2400
    val breathScale = breathTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(breathDuration, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-breath-scale",
    )
    val bobPhase = breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(breathDuration, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-breath-bob",
    )
    val swayPhase = breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(5200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-idle-sway",
    )
    val typingFast = breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(170, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-typing-fast",
    )
    val typingSlow = breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(260, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-typing-slow",
    )
    val gesturePhase = breathTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "mascot-gesture-phase",
    )
    val motionSpring = spring<Float>(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)
    val rotation = animateFloatAsState(
        targetValue = when (state) {
            MascotState.Thinking -> -8f
            MascotState.Listening -> 6f
            else -> 0f
        },
        animationSpec = motionSpring,
        label = "mascot-tilt",
    )
    val stateScale = animateFloatAsState(
        targetValue = if (state == MascotState.Happy) 1.08f else 1f,
        animationSpec = motionSpring,
        label = "mascot-bounce",
    )
    val alpha = animateFloatAsState(
        targetValue = if (state == MascotState.Dozing) 0.72f else 1f,
        animationSpec = motionSpring,
        label = "mascot-doze",
    )
    return remember(breathTransition, rotation, stateScale, alpha) {
        MascotMotionState(
            breathScale = breathScale,
            bobPhase = bobPhase,
            swayPhase = swayPhase,
            typingFast = typingFast,
            typingSlow = typingSlow,
            rotation = rotation,
            stateScale = stateScale,
            alpha = alpha,
            gesturePhase = gesturePhase,
        )
    }
}

/**
 * 在 Layer 阶段读取动画 State，只触发 GPU 图层变换，不触发组合与测量。
 * 待机态（still=true）不读无限过渡 State，保证逐帧完全静止且 0 图层失效。
 */
internal fun Modifier.applyMascotMotion(
    motion: MascotMotionState,
    state: MascotState,
    animated: Boolean,
): Modifier {
    if (!animated) return this
    val still = state == MascotState.Idle
    val swayAmplitude = when (state) {
        MascotState.Idle -> 3f
        MascotState.Listening, MascotState.Thinking, MascotState.Speaking, MascotState.Happy -> 1.5f
        else -> 0f
    }
    return this.graphicsLayer {
        val rot = motion.rotation.value
        val sScale = motion.stateScale.value
        val a = motion.alpha.value
        if (still) {
            scaleX = sScale
            scaleY = sScale
            rotationZ = rot
            translationY = 0f
            alpha = a
        } else {
            val gPhase = motion.gesturePhase.value
            val bScale = motion.breathScale.value
            val bob = motion.bobPhase.value
            val sway = if (swayAmplitude != 0f) (motion.swayPhase.value * 2f - 1f) * swayAmplitude else 0f
            val bobPx = 2.dp.toPx()
            val typingOffset = if (state == MascotState.Working) {
                val typingPx = 1.5.dp.toPx()
                (0.65f * motion.typingFast.value + 0.35f * motion.typingSlow.value) * typingPx
            } else {
                0f
            }
            scaleX = bScale * sScale
            scaleY = bScale * sScale
            rotationZ = rot + mascotGestureRotation(state, gPhase) + sway
            translationY = -bob * bobPx +
                mascotGestureBobDp(state, gPhase) * 1.dp.toPx() +
                typingOffset
            alpha = a
        }
    }
}

/**
 * 眨眼/嘴动的时间相位（0f–1f 一个周期）：走 rememberInfiniteTransition。
 * 返回 State 句柄，不在组合阶段读取 .value；animated=false 时不创建过渡。
 */
@Composable
private fun rememberMascotFacePhaseStates(animated: Boolean): Pair<State<Float>, State<Float>> {
    if (!animated) return ZERO_STATE to ZERO_STATE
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
    return blinkState to mouthState
}

/**
 * 分层脸部动画：眨眼（眼皮盖住眼睛）＋说话嘴动（嘴部椭圆张合）。
 * 改用单 Canvas 仅在 Draw 阶段读取相位 State，消除每帧 BoxWithConstraints 重组与布局分配。
 */
@Composable
internal fun MascotFaceOverlays(
    state: MascotState,
    animated: Boolean,
    hasCustomImage: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!faceOverlaysVisible(state, hasCustomImage)) return
    val (blinkState, mouthState) = rememberMascotFacePhaseStates(animated)
    val activeFaceAnimation = animated && state != MascotState.Idle
    Canvas(modifier) {
        val shown = maxOf(size.width, size.height)
        val offsetX = (size.width - shown) / 2f
        val offsetY = (size.height - shown) / 2f
        val openness = when {
            state == MascotState.Dozing -> 0.12f
            activeFaceAnimation -> blinkOpenness((blinkState.value * BLINK_CYCLE_MILLIS).toLong())
            else -> 1f
        }
        val minVisibleLidPx = 0.5.dp.toPx()
        if (openness < 1f) {
            val leftLidH = shown * LEFT_EYE.heightFrac * (1f - openness)
            if (leftLidH > minVisibleLidPx) {
                val w = shown * LEFT_EYE.widthFrac
                val r = minOf(w, leftLidH) / 2f
                drawRoundRect(
                    color = EYELID_COLOR,
                    topLeft = Offset(
                        offsetX + shown * (LEFT_EYE.centerXFrac - LEFT_EYE.widthFrac / 2f),
                        offsetY + shown * LEFT_EYE.topYFrac,
                    ),
                    size = Size(w, leftLidH),
                    cornerRadius = CornerRadius(r, r),
                )
            }
            val rightLidH = shown * RIGHT_EYE.heightFrac * (1f - openness)
            if (rightLidH > minVisibleLidPx) {
                val w = shown * RIGHT_EYE.widthFrac
                val r = minOf(w, rightLidH) / 2f
                drawRoundRect(
                    color = EYELID_COLOR,
                    topLeft = Offset(
                        offsetX + shown * (RIGHT_EYE.centerXFrac - RIGHT_EYE.widthFrac / 2f),
                        offsetY + shown * RIGHT_EYE.topYFrac,
                    ),
                    size = Size(w, rightLidH),
                    cornerRadius = CornerRadius(r, r),
                )
            }
        }
        if (state == MascotState.Speaking) {
            val mouth = if (activeFaceAnimation) {
                mouthOpenness((mouthState.value * MOUTH_CYCLE_MILLIS).toLong())
            } else {
                0f
            }
            val mouthWidth = shown * MOUTH.widthFrac
            val mouthHeight = shown * (MOUTH_CLOSED_HEIGHT_FRAC + (MOUTH.heightFrac - MOUTH_CLOSED_HEIGHT_FRAC) * mouth)
            val r = minOf(mouthWidth, mouthHeight) / 2f
            drawRoundRect(
                color = MOUTH_COLOR,
                topLeft = Offset(
                    offsetX + shown * (MOUTH.centerXFrac - MOUTH.widthFrac / 2f),
                    offsetY + shown * (MOUTH.topYFrac + MOUTH.heightFrac / 2f) - mouthHeight / 2f,
                ),
                size = Size(mouthWidth, mouthHeight),
                cornerRadius = CornerRadius(r, r),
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
    val motion = rememberMascotMotionState(state, animated = true)
    // 图片与分层脸部动画同在一个整体动作容器里，随呼吸/倾斜一起动。
    Box(modifier.applyMascotMotion(motion, state, animated = true)) {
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
