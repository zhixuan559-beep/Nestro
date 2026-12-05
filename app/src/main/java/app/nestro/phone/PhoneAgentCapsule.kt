package app.nestro.phone

import android.provider.Settings
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.nestro.MainActivity
import app.nestro.phone.virtualdisplay.mika.CAPSULE_THUMBNAIL_MAX_WIDTH_PX
import app.nestro.phone.virtualdisplay.mika.framesDiffer
import app.nestro.phone.virtualdisplay.mika.renderThumbnail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 悬浮胶囊（步骤 b：单对话主界面骨架，学 Mika）。
 * 离开 App 时在屏幕上层报任务进度：可拖动、点按回 App、点 × 关闭；
 * 需要用户接手时圆点变琥珀色提醒（其余时间白点，黑白单色纪律）。
 *
 * 挂在应用上下文上，用 TYPE_APPLICATION_OVERLAY（普通悬浮窗，需用户授予悬浮窗权限）；
 * 未授予悬浮窗权限时所有调用都是空操作，绝不抛异常、不影响任务执行。
 */
class PhoneAgentCapsule(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    /** 帧流收集域：服务销毁时 release() 取消；帧收集本身是独立 Job，hide/换源时只取消 Job。 */
    private val capsuleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var capsuleView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var labelView: TextView? = null
    private var dotView: View? = null
    /** 实时画面缩略图（第 4 轮第 2 项②后半）：无帧源时整个盒子 GONE，胶囊退回纯文案。 */
    private var thumbnailBox: FrameLayout? = null
    private var thumbnailView: ImageView? = null
    private var staleBadgeView: TextView? = null
    private var waitingView: TextView? = null
    /** 胶囊自有的缩略图拷贝：帧流的预览位图在下一帧到来 500ms 后就被回收，绝不能直接持有。 */
    private var ownedThumbnail: Bitmap? = null
    private var frameJob: Job? = null
    /** 帧源代际：attach/detach 各加一，post 到主线程的清理只在代际未变时生效，
     * 防止先 detach 后 attach 的清理排在后面、把新挂的缩略图盒子又藏起来。 */
    private var frameGeneration = 0
    private var isFrameStale: () -> Boolean = { false }
    private var hasReceivedFrame: () -> Boolean = { false }

    /** 用户点了 ×：本次隐藏，直到下一次任务开始才再出现。 */
    @Volatile
    var dismissed: Boolean = false
        private set

    fun show(label: String) = showOrUpdate(label, needsUser = false, forceShow = true)

    fun update(label: String, needsUser: Boolean) = showOrUpdate(label, needsUser, forceShow = false)

    /**
     * 接上虚拟屏 10fps 帧流：每帧缩成胶囊自有的拷贝放缩略图，内容没变不重画；
     * 每 500ms 轮询一次 stale——收到过帧、超过阈值没新帧就亮「画面已停止」。
     * frames 为 null（主屏执行、无虚拟会话）时退回纯文案胶囊，不报错。
     */
    fun attachFrameSource(
        frames: StateFlow<Bitmap?>?,
        isFrameStale: () -> Boolean = { false },
        hasReceivedFrame: () -> Boolean = { false },
    ) {
        mainHandler.post {
            // 本块已在主线程：旧收集与旧图直接在这里清，不走 detach 的 post，
            // 否则清理会排在本块之后、把刚挂好的盒子又藏起来。
            frameGeneration++
            frameJob?.cancel()
            frameJob = null
            mainHandler.removeCallbacks(staleCheck)
            ownedThumbnail?.recycle()
            ownedThumbnail = null
            thumbnailView?.setImageBitmap(null)
            staleBadgeView?.visibility = View.GONE
            if (frames == null) {
                thumbnailBox?.visibility = View.GONE
                waitingView?.visibility = View.GONE
                this.isFrameStale = { false }
                this.hasReceivedFrame = { false }
                return@post
            }
            this.isFrameStale = isFrameStale
            this.hasReceivedFrame = hasReceivedFrame
            thumbnailBox?.visibility = View.VISIBLE
            waitingView?.visibility = View.VISIBLE
            frameJob = capsuleScope.launch {
                frames.collect { frame ->
                    if (frame == null || frame.isRecycled) {
                        // 会话释放/尺寸重置时帧流先吐 null：清掉旧图、回到等待态。
                        ownedThumbnail?.recycle()
                        ownedThumbnail = null
                        thumbnailView?.setImageBitmap(null)
                        waitingView?.visibility = View.VISIBLE
                        staleBadgeView?.visibility = View.GONE
                        return@collect
                    }
                    val thumb = renderThumbnail(frame, CAPSULE_THUMBNAIL_MAX_WIDTH_PX) ?: return@collect
                    if (!framesDiffer(ownedThumbnail, thumb)) {
                        // 内容没变：这张拷贝没用上，直接回收，不重画。
                        thumb.recycle()
                        return@collect
                    }
                    ownedThumbnail?.recycle()
                    ownedThumbnail = thumb
                    thumbnailView?.setImageBitmap(thumb)
                    waitingView?.visibility = View.GONE
                }
            }
            mainHandler.post(staleCheck)
        }
    }

    /** 断开帧源：停收集、停 stale 轮询、回收胶囊自有的缩略图拷贝、缩略图盒子收起。
     * hide() 可能在工作线程调到，碰 View 的部分一律 post 到主线程；收集器也在主线程跑，
     * post 的清理一定排在正在执行的收集块之后，不会清完又被旧帧盖回去。 */
    fun detachFrameSource() {
        val generation = ++frameGeneration
        frameJob?.cancel()
        frameJob = null
        mainHandler.removeCallbacks(staleCheck)
        mainHandler.post {
            if (generation != frameGeneration) return@post
            ownedThumbnail?.recycle()
            ownedThumbnail = null
            thumbnailView?.setImageBitmap(null)
            thumbnailBox?.visibility = View.GONE
            staleBadgeView?.visibility = View.GONE
            waitingView?.visibility = View.GONE
        }
        isFrameStale = { false }
        hasReceivedFrame = { false }
    }

    private val staleCheck = object : Runnable {
        override fun run() {
            if (frameJob?.isActive != true) return
            val stale = hasReceivedFrame() && isFrameStale()
            staleBadgeView?.visibility = if (stale) View.VISIBLE else View.GONE
            mainHandler.postDelayed(this, 500)
        }
    }

    fun hide() {
        detachFrameSource()
        mainHandler.post {
            runCatching { capsuleView?.let { windowManager.removeView(it) } }
            capsuleView = null
            params = null
            labelView = null
            dotView = null
            thumbnailBox = null
            thumbnailView = null
            staleBadgeView = null
            waitingView = null
        }
    }

    /** 宿主销毁时调用：hide 之外再取消帧收集域，不留协程。 */
    fun release() {
        hide()
        capsuleScope.cancel()
    }

    private fun showOrUpdate(label: String, needsUser: Boolean, forceShow: Boolean) {
        mainHandler.post {
            if (dismissed && !forceShow) return@post
            if (forceShow) dismissed = false
            val view = capsuleView ?: buildCapsule().also { capsuleView = it }
            labelView?.text = label
            dotView?.background = dotDrawable(needsUser)
            if (params == null) {
                // 未授予悬浮窗权限时不挂窗、不报错：胶囊只是进度提示，绝不能挡任务执行。
                if (!Settings.canDrawOverlays(context)) return@post
                params = capsuleParams()
                runCatching { windowManager.addView(view, params) }
                    .onFailure {
                        capsuleView = null
                        params = null
                        labelView = null
                        dotView = null
                    }
            }
        }
    }

    private fun dotDrawable(needsUser: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (needsUser) Color.parseColor("#E8A33D") else Color.WHITE)
        }

    private fun buildCapsule(): LinearLayout {
        // 实时画面缩略图：54×96dp（约 9:16），黑底；无帧源时整个盒子 GONE，胶囊退回纯文案。
        val thumbWidth = (54 * density).roundToInt()
        val thumbHeight = (96 * density).roundToInt()
        val thumb = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(thumbWidth, thumbHeight)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
        }
        thumbnailView = thumb
        val waiting = TextView(context).apply {
            text = "等待画面…"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(thumbWidth, thumbHeight)
            visibility = View.GONE
        }
        waitingView = waiting
        val badge = TextView(context).apply {
            // 与预览窗同一文案、同一琥珀色（#E8A33D）：画面停了要能看出来。
            text = "画面已停止"
            setTextColor(Color.parseColor("#E8A33D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setBackgroundColor(Color.parseColor("#CC000000"))
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
            visibility = View.GONE
        }
        staleBadgeView = badge
        val thumbBox = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(thumbWidth, thumbHeight).apply {
                marginEnd = (10 * density).roundToInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 8 * density
                setColor(Color.BLACK)
            }
            clipToOutline = true
            addView(thumb)
            addView(waiting)
            addView(badge)
            visibility = View.GONE
        }
        thumbnailBox = thumbBox
        val dotSize = (8 * density).roundToInt()
        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                marginEnd = (8 * density).roundToInt()
            }
            background = dotDrawable(needsUser = false)
        }
        dotView = dot
        val label = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        labelView = label
        val close = TextView(context).apply {
            text = "×"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding((10 * density).roundToInt(), 0, 0, 0)
            setOnClickListener {
                dismissed = true
                hide()
            }
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                (14 * density).roundToInt(),
                (10 * density).roundToInt(),
                (12 * density).roundToInt(),
                (10 * density).roundToInt()
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20 * density
                setColor(Color.parseColor("#111111"))
            }
            addView(thumbBox)
            addView(dot)
            addView(label)
            addView(close)
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        row.setOnTouchListener { _, event ->
            val p = params ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = p.x
                    startY = p.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).roundToInt()
                    val dy = (event.rawY - downY).roundToInt()
                    if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                    p.x = startX + dx
                    p.y = startY + dy
                    runCatching { windowManager.updateViewLayout(row, p) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val intent = Intent(context, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        }
                        runCatching { context.startActivity(intent) }
                    }
                    true
                }
                else -> false
            }
        }
        return row
    }

    private fun capsuleParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (24 * density).roundToInt()
            y = (96 * density).roundToInt()
        }
}
