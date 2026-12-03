// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import android.content.Context
import android.content.res.Configuration

/**
 * 全局字号倍率。所有以 sp 设置的 TextView 文字都会随之缩放；
 * 自绘文字（如播放四角信息）改用 scaledDensity 后也能跟随。
 */
internal object AppFont {
    private const val PREFS = "appearance"
    private const val KEY = "fontScale"

    val scales = listOf(1.0f, 1.2f, 1.35f, 1.5f)
    val labels = listOf("标准 100%", "较大 120%", "大 135%", "超大 150%")
    const val DEFAULT = 1.2f

    fun load(context: Context): Float {
        val value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY, DEFAULT)
        return if (value >= 1f && value <= 2f) value else DEFAULT
    }

    fun select(context: Context, scale: Float) {
        require(scale in 1f..2f)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY, scale).apply()
    }

    fun index(context: Context): Int {
        val current = load(context)
        return scales.indexOfFirst { it == current }.takeIf { it >= 0 } ?: scales.indexOf(DEFAULT)
    }

    fun label(context: Context): String = labels[index(context)]

    /** 叠加在系统字号之上，避免电视系统已放大时失效；上限 2 倍防止极端裁切。 */
    fun wrap(context: Context): Context {
        val configuration = Configuration(context.resources.configuration)
        val effective = (configuration.fontScale * load(context)).coerceIn(1f, 2f)
        if (configuration.fontScale == effective) return context
        configuration.fontScale = effective
        return context.createConfigurationContext(configuration)
    }
}
