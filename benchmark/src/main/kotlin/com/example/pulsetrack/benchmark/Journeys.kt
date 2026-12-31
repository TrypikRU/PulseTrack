package com.example.pulsetrack.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

// This is intentionally a different package from both the phone app and the UI tests.
internal const val TARGET = "com.example.pulsetrack.perf"

internal fun MacrobenchmarkScope.node(tag: String): UiObject2 =
    checkNotNull(device.wait(Until.findObject(By.res(tag)), 8_000)) { "Missing UI element: $tag" }

internal fun MacrobenchmarkScope.overview() {
    startActivityAndWait()
    node("rings")
}

internal fun MacrobenchmarkScope.explore() {
    node("tab/workouts").click()
    node("catalog").click()
    node("search")
    device.swipe(
        device.displayWidth / 2,
        device.displayHeight * 3 / 4,
        device.displayWidth / 2,
        device.displayHeight / 3,
        25,
    )
    device.waitForIdle()
    device.pressBack()
    node("openWorkout")
    node("tab/statistics").click()
    node("period/Week").click()
    node("trendPlot")
    device.waitForIdle()
    val plot = node("trendPlot").visibleBounds
    device.click(plot.centerX(), plot.centerY())
    device.swipe(
        plot.right - plot.width() / 5,
        plot.centerY(),
        plot.left + plot.width() / 5,
        plot.centerY(),
        24,
    )
    node("calendar").click()
    node("calendarWeek").click()
    node("calendarPager")
    device.waitForIdle()
    node("tab/overview").click()
    node("rings")
}
