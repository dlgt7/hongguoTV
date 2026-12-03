// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextUtils
import android.view.View
import java.util.Locale
import kotlin.math.roundToInt

/** 四角信息的纯 JVM 格式化逻辑，与 guoapp 的 PlaybackHud 保持一致。 */
internal object PlaybackHudFormat {
    /** mm:ss，超过一小时显示 h:mm:ss。 */
    fun clock(valueMs: Long): String {
        val seconds = (valueMs.coerceAtLeast(0) / 1000).coerceAtMost(999999)
        fun two(value: Long) = (value % 60).toString().padStart(2, '0')
        val minutesSeconds = "${two(seconds / 60)}:${two(seconds)}"
        return if (seconds >= 3600) "${seconds / 3600}:$minutesSeconds" else minutesSeconds
    }

    /** 低于 1 KB/s 时不显示估算值，避免弱网下跳动误导。 */
    fun speed(kbps: Double): String = if (kbps > 1) "~${kbps.roundToInt()} KB/s" else "--"

    /** 系统时间 HH:mm，按当前 Locale 的零填充规则。 */
    fun wallClock(hour: Int, minute: Int): String =
        String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
}

/**
 * 由缓冲推进量估算实时下载速度：缓冲毫秒增量 / 墙上时间增量 × 187.5（约 1.5 Mbps 每单位速率）。
 * 使用 0.6/0.4 指数平滑，与 guoapp 的 PlaybackHud 相同。
 */
internal class DownloadSpeedMeter {
    private var lastWallMs = -1L
    private var lastBufferedMs = -1L
    private var smoothed = 0.0

    fun sample(bufferedMs: Long, wallMs: Long): Double {
        if (lastWallMs < 0 || bufferedMs < lastBufferedMs) {
            // 首次采样或 seek 导致缓冲回退：重置基线，不产生虚假速度。
            lastWallMs = wallMs
            lastBufferedMs = bufferedMs
            return smoothed
        }
        val elapsed = wallMs - lastWallMs
        val advanced = bufferedMs - lastBufferedMs
        lastWallMs = wallMs
        lastBufferedMs = bufferedMs
        if (elapsed <= 0) return smoothed
        val instant = advanced.toDouble() / elapsed * 187.5
        smoothed = smoothed * 0.6 + instant * 0.4
        return smoothed
    }

    fun reset() {
        lastWallMs = -1
        lastBufferedMs = -1
        smoothed = 0.0
    }
}

/** 播放时四角信息覆盖层：不聚焦、不拦截触摸，仅绘制文字。 */
internal class PlaybackHudView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    // 用 scaledDensity 让四角信息跟随系统字号及应用内「字体大小」设置。
    private val textPx = 16f * context.resources.displayMetrics.scaledDensity
    private val shadow =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 0, 0, 0)
            textSize = this@PlaybackHudView.textPx
        }
    private val paint =
        android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = this@PlaybackHudView.textPx
        }
    private var title = ""
    private var clock = ""
    private var progress = ""
    private var speed = ""

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun update(title: String, clock: String, progress: String, speed: String) {
        if (this.title == title && this.clock == clock && this.progress == progress && this.speed == speed) return
        this.title = title
        this.clock = clock
        this.progress = progress
        this.speed = speed
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val inset = 16f * density
        val topBaseline = inset + textPx
        val bottomBaseline = height.toFloat() - inset
        val clockWidth = paint.measureText(clock)
        val speedWidth = paint.measureText(speed)
        val titleRoom = (width - 2 * inset - clockWidth - 12f * density).coerceAtLeast(1f)
        val shownTitle = TextUtils.ellipsize(title, paint, titleRoom, TextUtils.TruncateAt.END).toString()
        draw(canvas, shownTitle, inset, topBaseline)
        draw(canvas, clock, width - inset - clockWidth, topBaseline)
        draw(canvas, progress, inset, bottomBaseline)
        draw(canvas, speed, width - inset - speedWidth, bottomBaseline)
    }

    private fun draw(canvas: Canvas, text: String, x: Float, y: Float) {
        canvas.drawText(text, x + density, y + density, shadow)
        canvas.drawText(text, x, y, paint)
    }
}
