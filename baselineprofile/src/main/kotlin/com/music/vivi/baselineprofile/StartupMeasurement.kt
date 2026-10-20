package com.music.vivi.baselineprofile

import android.os.Bundle
import android.os.SystemClock
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupMeasurement {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun startup() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val targetPackage = args.getString("measureTargetPackage")
            ?: "com.vivi.vivimusic.benchmark"
        val series = args.getString("baselineMode") ?: error("Missing baselineMode")
        check(series == "disabled" || series == "required")
        var warmups = 0
        var measured = 0
        rule.measureRepeated(
            packageName = targetPackage,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(
                baselineProfileMode = if (series == "required") {
                    BaselineProfileMode.Require
                } else {
                    BaselineProfileMode.Disable
                },
                warmupIterations = 3,
            ),
            startupMode = StartupMode.COLD,
            iterations = 10,
            setupBlock = { pressHome() },
        ) {
            val sample = iteration
            if (sample == null) warmups++ else measured++
            if (sample == 0) {
                instrumentation.sendStatus(0, Bundle().apply {
                    putString("mimusicArtState", device.executeShellCommand("dumpsys package $targetPackage"))
                })
            }
            val start = SystemClock.elapsedRealtime()
            val launch = device.executeShellCommand(
                "am start -W -S -n $targetPackage/com.music.vivi.MainActivity",
            )
            check(launch.contains("Status: ok")) { "Launch failed: $launch" }
            val totalTime = Regex("TotalTime: (\\d+)").find(launch)?.groupValues?.get(1)?.toLong()
                ?: error("Missing TotalTime: $launch")
            val waitTime = Regex("WaitTime: (\\d+)").find(launch)?.groupValues?.get(1)?.toLong()
                ?: error("Missing WaitTime: $launch")
            val deadline = start + 30_000
            var homeTime: Long? = null
            var remoteTime: Long? = null
            var maxProbeTime = 0L
            while (SystemClock.elapsedRealtime() < deadline) {
                val probeStart = SystemClock.elapsedRealtime()
                if (homeTime == null && device.hasObject(By.res("home_ready"))) {
                    homeTime = SystemClock.elapsedRealtime() - start
                }
                if (remoteTime == null && device.hasObject(By.res("home_remote_available"))) {
                    remoteTime = SystemClock.elapsedRealtime() - start
                }
                maxProbeTime = maxOf(maxProbeTime, SystemClock.elapsedRealtime() - probeStart)
                if (homeTime != null && remoteTime != null) break
                SystemClock.sleep(250)
            }
            check(homeTime != null) { "Home was not usable within 30 seconds" }
            val json = JSONObject()
                .put("series", series)
                .put("iteration", sample ?: JSONObject.NULL)
                .put("kind", if (sample == null) "warmup" else "measured")
                .put("totalTimeMs", totalTime)
                .put("waitTimeMs", waitTime)
                .put("homeProxyMs", homeTime)
                .put("remoteProxyMs", remoteTime ?: JSONObject.NULL)
                .put("maxProbeMs", maxProbeTime)
            instrumentation.sendStatus(0, Bundle().apply {
                putString("mimusicStartup", json.toString())
            })
            SystemClock.sleep(5000)
        }
        check(warmups == 3 && measured == 10) { "Expected 3 warmups and 10 starts, got $warmups/$measured" }
    }
}
