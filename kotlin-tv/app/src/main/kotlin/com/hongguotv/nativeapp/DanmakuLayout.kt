// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import kotlin.math.ceil

internal data class DanmakuItem(val id: String, val text: String, val timeMs: Long)

internal data class ScheduledDanmaku(
    val text: String,
    /** 源弹幕 id，彩色模式下据此稳定取色；合并弹幕保留最早一条的 id。 */
    val id: String,
    val startMs: Long,
    val lane: Int,
    val endMs: Long,
    val count: Int,
    val widthPx: Float,
) {
    fun xAt(timeMs: Long, viewportWidthPx: Int): Float =
        viewportWidthPx - (viewportWidthPx + widthPx) * (timeMs - startMs).toFloat() / (endMs - startMs)
}

/** 弹幕取色方式，与 guoapp 的 DanmakuColorMode 保持一致。 */
internal enum class DanmakuColorMode(val preference: String, val label: String) {
    NORMAL("normal", "默认"),
    COLORFUL("colorful", "彩色"),
    GRADIENT("gradient", "渐变");

    companion object {
        fun fromPreference(value: String?): DanmakuColorMode =
            entries.firstOrNull { it.preference == value } ?: NORMAL
    }
}

/** 纯 JVM 可测的取色逻辑：ARGB 整数，不依赖 android.graphics.Color。 */
internal object DanmakuPalette {
    /** 默认模式下的固定色选项，顺序与 FIXED_LABELS 对应。 */
    val FIXED = intArrayOf(
        0xFFFFFFFF.toInt(), // 白色
        0xFFFFE066.toInt(), // 黄色
        0xFF66E0FF.toInt(), // 青色
        0xFFFF8FB8.toInt(), // 粉色
        0xFF8CF08C.toInt(), // 绿色
    )
    val FIXED_LABELS = listOf("白色", "黄色", "青色", "粉色", "绿色")

    /** 彩色模式调色板，取自 guoapp 的 _colorfulPalette。 */
    val COLORFUL = intArrayOf(
        0xFFFFFFFF.toInt(), // 白
        0xFFFF5252.toInt(), // 红
        0xFFFFEB3B.toInt(), // 黄
        0xFF69F0AE.toInt(), // 绿
        0xFF40C4FF.toInt(), // 青
        0xFFE040FB.toInt(), // 紫
        0xFFFFAB40.toInt(), // 橙
    )

    /** 渐变模式终点色（青色），起点为固定色。 */
    val GRADIENT_END = 0xFF00FFFF.toInt()

    fun fixedColor(index: Int): Int = FIXED[index.coerceIn(FIXED.indices)]

    /** 与 guoapp 相同的 31 进制哈希，保证同一弹幕 id 每次颜色一致。 */
    fun colorFor(id: String): Int {
        var hash = 0
        for (char in id) hash = (hash * 31 + char.code) and 0x7FFFFFFF
        return COLORFUL[hash % COLORFUL.size]
    }
}

internal data class DanmakuRegion(val topPx: Int, val heightPx: Int) {
    fun laneCount(textHeightPx: Int, lineHeightPx: Int, maxRows: Int): Int =
        if (heightPx < textHeightPx) 0 else minOf(maxRows, 1 + (heightPx - textHeightPx) / lineHeightPx)
}

internal enum class DanmakuArea(val preference: String, val label: String, private val fraction: Float) {
    TOP_EIGHTH("top_eighth", "顶部 1/8", 0.125f),
    TOP_QUARTER("top_quarter", "顶部 1/4", 0.25f),
    TOP_HALF("top", "顶部 1/2", 0.5f),
    TOP_THREE_QUARTERS("top_three_quarters", "顶部 3/4", 0.75f),
    FULL("full", "全屏", 1f),
    MIDDLE("middle", "中部 1/2", 0.5f),
    BOTTOM("bottom", "底部 1/2", 0.5f);

    fun region(viewHeightPx: Int, topInsetPx: Int, bottomInsetPx: Int, textHeightPx: Int): DanmakuRegion {
        val available = (viewHeightPx - topInsetPx - bottomInsetPx).coerceAtLeast(0)
        val height = (available * fraction).toInt().coerceAtLeast(textHeightPx).coerceAtMost(available)
        val space = available - height
        val offset = when (this) {
            MIDDLE -> space / 2
            BOTTOM -> space
            else -> 0
        }
        return DanmakuRegion(topInsetPx + offset, height)
    }

    companion object {
        fun fromPreference(value: String?): DanmakuArea = entries.firstOrNull { it.preference == value } ?: TOP_HALF
    }
}

internal object DanmakuLayout {
    /** 同轨道两条弹幕开始滚动的最小时间间隔。 */
    const val MIN_GAP_MS = 400L

    /** 限制顺延时间，让弹幕尽量留在对应剧情附近。 */
    const val MAX_DELAY_MS = 3000L

    /**
     * @param lanes 显示区域实际能容纳的轨道数
     * @param travelMs 单条弹幕完整穿过屏幕的时间
     * @param merge 五秒内相同文本是否合并为「文字 ×N」，保留最早出现时间
     * @param allowOverlap 轨道挤满时是否仍显示无法及时排入的弹幕
     */
    fun assign(
        items: List<DanmakuItem>,
        lanes: Int,
        travelMs: Int,
        viewportWidthPx: Int,
        gapPx: Int,
        merge: Boolean = true,
        allowOverlap: Boolean = false,
        maxDelayMs: Long = MAX_DELAY_MS,
        measureText: (String) -> Float,
    ): List<ScheduledDanmaku> {
        if (items.isEmpty() || lanes <= 0 || travelMs <= 0 || viewportWidthPx <= 0) return emptyList()
        // 先按真实 id 去重，避免重叠时间段重复计数；相同文字只在五秒内合并。
        val unique = items.distinctBy { it.id.ifBlank { "${it.timeMs}:${it.text}" } }
            .sortedWith(compareBy<DanmakuItem> { it.timeMs }.thenBy { it.id })
        data class Prepared(val text: String, val id: String, val atMs: Long, val count: Int)
        val prepared = mutableListOf<Prepared>()
        val latest = mutableMapOf<String, Int>()
        for (item in unique) {
            val text = item.text.trim()
            if (text.isEmpty()) continue
            val index = if (merge) latest[text] else null
            val previous = index?.let { prepared[it] }
            if (previous != null && item.timeMs - previous.atMs <= 5000L) {
                // 合并弹幕保留最早一条的 id，彩色取色因此稳定。
                prepared[index!!] = previous.copy(count = previous.count + 1)
            } else {
                latest[text] = prepared.size
                prepared += Prepared(text, item.id, item.timeMs, 1)
            }
        }

        val lastOnLane = arrayOfNulls<ScheduledDanmaku>(lanes)
        val clearanceMs = LongArray(lanes)
        val output = ArrayList<ScheduledDanmaku>(prepared.size)
        var overflowCount = 0
        for ((text, id, at, count) in prepared) {
            val display = if (count > 1) "$text ×$count" else text
            val widthPx = measureText(display)
            val clearance = ceil(travelMs * (widthPx.toDouble() + gapPx) / (viewportWidthPx + widthPx))
                .toLong().coerceAtLeast(MIN_GAP_MS)
            var bestLane = 0
            var bestStart = Long.MAX_VALUE
            for (lane in 0 until lanes) {
                val previous = lastOnLane[lane]
                // 前条尾部先离开入口，较长的后条也须等到追不上前条才入轨。
                val earliest = if (previous == null) at
                    else maxOf(at, previous.startMs + maxOf(clearanceMs[lane], clearance))
                if (earliest < bestStart) {
                    bestStart = earliest
                    bestLane = lane
                }
            }
            val latestStart = at + maxDelayMs.coerceAtLeast(0)
            if (bestStart > latestStart) {
                if (!allowOverlap) continue
                bestLane = overflowCount++ % lanes
                bestStart = latestStart
            }
            val item = ScheduledDanmaku(display, id, bestStart, bestLane, bestStart + travelMs, count, widthPx)
            lastOnLane[bestLane] = item
            clearanceMs[bestLane] = clearance
            output += item
        }
        output.sortBy { it.startMs }
        return output
    }

    fun firstStartingAfter(items: List<ScheduledDanmaku>, timeMs: Long): Int {
        var low = 0
        var high = items.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (items[mid].startMs <= timeMs) low = mid + 1 else high = mid
        }
        return low
    }
}
