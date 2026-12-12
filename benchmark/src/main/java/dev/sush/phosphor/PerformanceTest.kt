package dev.sush.phosphor

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import org.junit.Rule
import org.junit.Test

private const val TARGET = "dev.sush.phosphor.benchmark"

private fun MacrobenchmarkScope.browse() {
    val x = device.displayWidth / 2
    val y = device.displayHeight / 4
    repeat(3) {
        device.swipe(x, 3 * y, x, y, 24)
        device.waitForIdle()
    }
}

class PerformanceTest {
    @get:Rule val benchmark = MacrobenchmarkRule()

    @Test fun coldStart() = benchmark.measureRepeated(
        packageName = TARGET, metrics = listOf(StartupTimingMetric()), iterations = 10,
        startupMode = StartupMode.COLD, compilationMode = CompilationMode.None(),
        setupBlock = { pressHome() },
    ) { startActivityAndWait() }

    @Test fun gallery() = benchmark.measureRepeated(
        packageName = TARGET, metrics = listOf(FrameTimingMetric()), iterations = 5,
        setupBlock = { killProcess(); startActivityAndWait() },
    ) { browse() }
}

class GenerateProfile {
    @get:Rule val profile = BaselineProfileRule()

    @Test fun startupAndBrowse() = profile.collect(packageName = TARGET) {
        pressHome()
        startActivityAndWait()
        browse()
    }
}
