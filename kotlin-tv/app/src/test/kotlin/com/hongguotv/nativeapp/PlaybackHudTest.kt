// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackHudTest {
    @Test
    fun clockFormatsMinutesAndHours() {
        assertEquals("00:00", PlaybackHudFormat.clock(0))
        assertEquals("00:05", PlaybackHudFormat.clock(5000))
        assertEquals("01:05", PlaybackHudFormat.clock(65_000))
        assertEquals("1:01:05", PlaybackHudFormat.clock(3_665_000))
        assertEquals("00:00", PlaybackHudFormat.clock(-1))
    }

    @Test
    fun speedHidesWeakEstimateAndRoundsStrongOne() {
        assertEquals("--", PlaybackHudFormat.speed(0.0))
        assertEquals("--", PlaybackHudFormat.speed(1.0))
        assertEquals("~2 KB/s", PlaybackHudFormat.speed(1.6))
        assertEquals("~188 KB/s", PlaybackHudFormat.speed(187.5))
    }

    @Test
    fun wallClockPadsHourAndMinute() {
        assertEquals("09:07", PlaybackHudFormat.wallClock(9, 7))
        assertEquals("23:59", PlaybackHudFormat.wallClock(23, 59))
    }

    @Test
    fun speedMeterSmoothsBufferAdvanceAndResetsOnSeek() {
        val meter = DownloadSpeedMeter()
        // 首次采样只建立基线，不产生速度。
        assertEquals(0.0, meter.sample(1000, 0), 0.0)
        // 1 秒内缓冲前进 1000ms -> 187.5 KB/s，平滑后为 75。
        assertEquals(75.0, meter.sample(2000, 1000), 0.0)
        assertEquals(120.0, meter.sample(3000, 2000), 0.0)
        // 缓冲回退（seek）不产生负速度，平滑值保持。
        assertEquals(120.0, meter.sample(500, 3000), 0.0)
        meter.reset()
        assertEquals(0.0, meter.sample(500, 4000), 0.0)
    }

    @Test
    fun cornerInfoDefaultsOnAndPersistsExplicitOff() {
        assertEquals(true, ViewingPreferences.decode(emptyMap<String, Any>()).cornerInfo)
        assertEquals(false, ViewingPreferences.decode(mapOf("cornerInfo" to false)).cornerInfo)
        assertEquals(true, ViewingPreferences.decode(mapOf("cornerInfo" to "false")).cornerInfo)
    }
}
