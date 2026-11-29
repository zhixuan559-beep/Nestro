package app.nestro.ui

import android.content.SharedPreferences
import android.graphics.BitmapFactory
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.nestro.R

/**
 * 改版第 f 步：虚拟形象系统（学 Meta Muse 的玩法，本地分层动画实现，不上云端视频生成模型、不上真 3D 引擎）。
 * 旗舰是毛绒拟真 3D 卡皮巴拉；红线：绝不使用婉儿的形象/脸做产品虚拟形象。
 * 主场是聊天顶栏正中的头像位（圆润软框）；聊天旁小窗与视频全屏是同一吉祥物的放大模式，三处状态一致。
 * 内置形象按状态选图（聆听/干活有专属姿态图）；用户上传的造型图享受同套整体状态动作。
 */

/** 吉祥物状态：常态眨眼呼吸、聆听、思考、干活、说话、完成开心、闲置打盹。 */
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

/** 状态驱动的整体动作参数：呼吸缩放、倾斜、透明度；三处（顶栏/小窗/全屏）共用同一套。 */
internal data class MascotMotion(val scale: Float, val rotation: Float, val alpha: Float)

@Composable
internal fun rememberMascotMotion(state: MascotState, animated: Boolean): MascotMotion {
    // 呼吸：常态 2.4 秒一呼，打盹放慢到 4 秒；说话时叠加快速脉冲（嘴动感）。
    val breathTransition = rememberInfiniteTransition(label = "mascot-breath")
    val breathScale by breathTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (state == MascotState.Dozing) 4000 else 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-breath-scale",
    )
    val speakTransition = rememberInfiniteTransition(label = "mascot-speak")
    val speakScale by speakTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mascot-speak-scale",
    )
    val rotation by animateFloatAsState(
        targetValue = when (state) {
            MascotState.Thinking -> -8f
            MascotState.Listening -> 6f
            else -> 0f
        },
        animationSpec = tween(NestroMotion.STANDARD),
        label = "mascot-tilt",
    )
    val stateScale by animateFloatAsState(
        targetValue = if (state == MascotState.Happy) 1.08f else 1f,
        animationSpec = tween(NestroMotion.STANDARD),
        label = "mascot-bounce",
    )
    val alpha by animateFloatAsState(
        targetValue = if (state == MascotState.Dozing) 0.72f else 1f,
        animationSpec = tween(NestroMotion.STANDARD),
        label = "mascot-doze",
    )
    val scale = (if (animated) breathScale else 1f) *
        (if (animated && state == MascotState.Speaking) speakScale else 1f) *
        (if (animated) stateScale else 1f)
    return MascotMotion(
        scale = scale,
        rotation = if (animated) rotation else 0f,
        alpha = if (animated) alpha else 1f,
    )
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
    val graphics = Modifier.graphicsLayer(
        scaleX = motion.scale,
        scaleY = motion.scale,
        rotationZ = motion.rotation,
        alpha = motion.alpha,
    )
    if (customImage != null) {
        Image(
            customImage,
            contentDescription = contentDescription,
            modifier = modifier.then(graphics),
            contentScale = contentScale,
        )
    } else {
        Image(
            painterResource(mascotImageRes(state)),
            contentDescription = contentDescription,
            modifier = modifier.then(graphics),
            contentScale = contentScale,
        )
    }
}
