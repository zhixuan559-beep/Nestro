/*
 * Adapted from Mika (https://github.com/wangzan101/Mika).
 * Copyright (C) 2026 wangzan101.
 * Licensed under the Apache License, Version 2.0.
 * Original: app/src/main/java/com/wangzan101/mika/cap/phone/display/AgentDisplay.kt
 * Adaptations: Nestro package namespace and narrow MikaVirtualDisplayShell interface.
 */
package app.nestro.phone.virtualdisplay.mika

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/** 画面停滞阈值：超过这么久没收到新帧，就认为画面停了（stale 信号）。 */
const val VIRTUAL_FRAME_STALE_THRESHOLD_MS = 2_000L

/**
 * 纯函数：上次收帧时间 + 当前时间 → 画面是否已停。
 * 从未收到过不算停（等首帧）；超过阈值才算停，避免 10fps 帧间隔造成误报。
 */
fun isVirtualFrameStale(
    lastFrameAtMillis: Long,
    nowMillis: Long,
    thresholdMs: Long = VIRTUAL_FRAME_STALE_THRESHOLD_MS,
): Boolean = lastFrameAtMillis > 0 && nowMillis - lastFrameAtMillis > thresholdMs

/** 纯函数：整帧字节数（带行填充的宽 × 高 × 4）。 */
fun stridedFrameBytes(strideWidth: Int, height: Int): Int = strideWidth * height * 4

/**
 * 第18轮照 Mika copyStridedFrame：ImageReader 最后一行可能不带填充，
 * 缓冲比整帧短时先垫等长缓冲再拷进位图，返回可复用的垫缓冲。
 */
fun copyStridedFrame(
    bitmap: Bitmap,
    source: java.nio.ByteBuffer,
    scratch: java.nio.ByteBuffer?,
): java.nio.ByteBuffer? {
    val needed = stridedFrameBytes(bitmap.width, bitmap.height)
    val available = source.remaining()
    if (available >= needed) {
        bitmap.copyPixelsFromBuffer(source)
        return scratch
    }
    val padded = if (scratch != null && scratch.capacity() >= needed) scratch
        else java.nio.ByteBuffer.allocateDirect(needed)
    padded.clear()
    padded.put(source)
    padded.position(0)
    padded.limit(needed)
    bitmap.copyPixelsFromBuffer(padded)
    return padded
}

/** Dedicated virtual-screen frame receiver. Frames are capped at 10fps. */
class MikaAgentDisplay(
    private val shell: MikaVirtualDisplayShell,
    @Volatile private var bufferWidth: Int,
    @Volatile private var bufferHeight: Int,
    private var dpi: Int,
    private val displayManager: DisplayManager,
) {
    private val thread = HandlerThread("nestro-agent-display").apply { start() }
    private val handler = Handler(thread.looper)
    private var reader = ImageReader.newInstance(bufferWidth, bufferHeight, PixelFormat.RGBA_8888, 2)

    val displayId: Int
    private val geometry get() = DisplayFrameGeometry(
        bufferWidth, bufferHeight,
        displayManager.getDisplay(displayId)?.rotation ?: Surface.ROTATION_0
    )
    val width: Int get() = geometry.width
    val height: Int get() = geometry.height

    private val _frames = MutableStateFlow<Bitmap?>(null)
    val frames: StateFlow<Bitmap?> = _frames.asStateFlow()

    private val frameLock = Any()
    private var fullFrame: Bitmap? = null
    private var scratch: java.nio.ByteBuffer? = null
    // Compose may still be drawing the previous StateFlow value after a new frame arrives.
    // Retire preview bitmaps briefly, then recycle them instead of leaking 10 new bitmaps/sec.
    private var previewFrame: Bitmap? = null
    private val retiredPreviewFrames = mutableSetOf<Bitmap>()
    private var hasFrame = false
    private var frameGeometry = DisplayFrameGeometry(bufferWidth, bufferHeight, Surface.ROTATION_0)
    private var lastProcessedAt = 0L
    private var pending = false
    private var frameTimestampNanos = 0L
    @Volatile private var lastFrameReceivedAtMillis = 0L
    @Volatile private var released = false

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var previewLimit = 360

    private val process = Runnable {
        pending = false
        lastProcessedAt = SystemClock.uptimeMillis()
        processLatest()
    }

    init {
        val id = try {
            shell.createDisplay(reader.surface, bufferWidth, bufferHeight, dpi)
        } catch (t: Throwable) {
            closeLocal()
            throw t
        }
        if (id < 0) {
            closeLocal()
            throw IllegalStateException("createDisplay failed")
        }
        displayId = id
        reader.setOnImageAvailableListener({ schedule() }, handler)
        handler.post { schedule() }
    }

    /** Replace the frame surface without changing display ID or the app task on that display. */
    suspend fun resize(newWidth: Int, newHeight: Int, newDpi: Int): Boolean = suspendCancellableCoroutine { continuation ->
        if (released) { continuation.resume(false); return@suspendCancellableCoroutine }
        val posted = handler.post {
            if (!continuation.isActive) return@post
            if (released) { continuation.resume(false); return@post }
            val target = geometry.resized(newWidth, newHeight)
            if (bufferWidth == target.bufferWidth && bufferHeight == target.bufferHeight && dpi == newDpi) {
                if (continuation.isActive) continuation.resume(true); return@post
            }
            var next: ImageReader? = null
            val resized = try {
                next = ImageReader.newInstance(target.bufferWidth, target.bufferHeight, PixelFormat.RGBA_8888, 2)
                if (!shell.resizeDisplay(displayId, next.surface, target.bufferWidth, target.bufferHeight, newDpi)) false else {
                    reader.setOnImageAvailableListener(null, null)
                    reader.close()
                    synchronized(frameLock) {
                        previewLimit = 720
                        bufferWidth = target.bufferWidth
                        bufferHeight = target.bufferHeight
                        dpi = newDpi
                        fullFrame?.recycle()
                        fullFrame = null
                        hasFrame = false
                        frameTimestampNanos = 0L
                        lastFrameReceivedAtMillis = 0L
                        _frames.value = null
                    }
                    reader = next
                    next = null
                    reader.setOnImageAvailableListener({ schedule() }, handler)
                    schedule()
                    true
                }
            } catch (_: Exception) { false }
            finally { next?.close() }
            if (continuation.isActive) continuation.resume(resized)
        }
        if (!posted && continuation.isActive) continuation.resume(false)
    }

    private fun schedule() {
        if (pending || released) return
        pending = true
        val wait = lastProcessedAt + FRAME_INTERVAL_MS - SystemClock.uptimeMillis()
        if (wait > 0) handler.postDelayed(process, wait) else handler.post(process)
    }

    private fun processLatest() {
        if (released) return
        val image = try {
            reader.acquireLatestImage()
        } catch (t: Throwable) {
            Log.w(TAG, "acquireLatestImage failed: ${t.javaClass.simpleName}", t)
            null
        } ?: return
        try {
            val plane = image.planes[0]
            val strideWidth = plane.rowStride / plane.pixelStride
            val capturedGeometry = geometry
            synchronized(frameLock) {
                var bmp = fullFrame
                if (bmp == null || bmp.width != strideWidth) {
                    bmp?.recycle()
                    bmp = Bitmap.createBitmap(strideWidth, bufferHeight, Bitmap.Config.ARGB_8888)
                    fullFrame = bmp
                }
                // 第18轮照 Mika copyStridedFrame：最后一行可能不带填充，缓冲比整帧短，
                // 直拷会抛异常打死帧线程；先垫等长缓冲再拷。
                scratch = copyStridedFrame(bmp!!, plane.buffer, scratch)
                hasFrame = true
                frameTimestampNanos = image.timestamp
                lastFrameReceivedAtMillis = SystemClock.uptimeMillis()
                frameGeometry = capturedGeometry
                val nextPreview = uprightDisplayFrame(
                    bmp, capturedGeometry, capturedGeometry.previewWidth(previewLimit), paint
                )
                val previousPreview = previewFrame
                previewFrame = nextPreview
                _frames.value = nextPreview
                if (previousPreview != null) {
                    retiredPreviewFrames += previousPreview
                    handler.postDelayed({
                        synchronized(frameLock) {
                            if (retiredPreviewFrames.remove(previousPreview) && !previousPreview.isRecycled) {
                                previousPreview.recycle()
                            }
                        }
                    }, PREVIEW_RETIRE_DELAY_MS)
                }
            }
        } catch (t: Throwable) {
            // 第18轮：单帧处理失败只丢这一帧、记日志，绝不打死帧线程让小窗永远等画面。
            Log.w(TAG, "processLatest failed: ${t.javaClass.simpleName}", t)
        } finally {
            image.close()
        }
    }

    fun latestFramePng(): ByteArray? {
        val crop = latestFrameBitmap() ?: return null
        return try {
            ByteArrayOutputStream().also { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        } finally {
            crop.recycle()
        }
    }

    fun lastFrameAt(): Long? = synchronized(frameLock) {
        frameTimestampNanos.takeIf { !released && it > 0 }
    }

    /** 最近一次收到虚拟屏画面的时间（uptime 毫秒）；从未收到返回 0。 */
    fun lastFrameReceivedAtMillis(): Long = lastFrameReceivedAtMillis

    /** 画面是否已停：收到过画面、且距今超过阈值（第 4 轮第 2 项② stale 信号）。 */
    fun isFrameStale(
        nowMillis: Long = SystemClock.uptimeMillis(),
        thresholdMs: Long = VIRTUAL_FRAME_STALE_THRESHOLD_MS,
    ): Boolean = isVirtualFrameStale(lastFrameReceivedAtMillis, nowMillis, thresholdMs)

    fun latestFrameBitmap(): Bitmap? = synchronized(frameLock) {
        val bmp = fullFrame
        if (!hasFrame || bmp == null) null else uprightDisplayFrame(bmp, frameGeometry, paint = paint)
    }

    fun release() {
        if (released) return
        released = true
        runCatching { shell.releaseDisplay(displayId) }
        closeLocal()
        _frames.value = null
    }

    private fun closeLocal() {
        released = true
        handler.removeCallbacks(process)
        handler.post {
            reader.close()
            val retired = synchronized(frameLock) {
                val frames = retiredPreviewFrames.toList() + listOfNotNull(previewFrame, fullFrame)
                retiredPreviewFrames.clear()
                previewFrame = null
                fullFrame = null
                hasFrame = false
                frameTimestampNanos = 0L
                lastFrameReceivedAtMillis = 0L
                _frames.value = null
                frames.distinct()
            }
            // Let Compose finish the frame currently on screen before releasing its bitmap.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                retired.forEach { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
            }, PREVIEW_RETIRE_DELAY_MS)
        }
        thread.quitSafely()
    }

    private companion object {
        const val TAG = "MikaAgentDisplay"
        const val FRAME_INTERVAL_MS = 100L
        const val PREVIEW_RETIRE_DELAY_MS = 500L
    }
}
