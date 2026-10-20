package com.music.vivi.baselineprofile

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupBaselineProfile {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startup() {
        val args = InstrumentationRegistry.getArguments()
        val targetPackage = args.getString("targetPackageName")
            ?: args.getString("androidx.benchmark.targetPackageName")
            ?: error("Missing target package argument")
        if (Build.VERSION.SDK_INT >= 33) {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            check(device.executeShellCommand("pm grant $targetPackage android.permission.POST_NOTIFICATIONS").isBlank())
        }
        rule.collect(packageName = targetPackage, includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait(
                Intent(Intent.ACTION_MAIN)
                    .setComponent(ComponentName(targetPackage, "com.music.vivi.MainActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            check(device.wait(Until.hasObject(By.res("home_ready")), 30_000)) {
                "Home was not usable within 30 seconds"
            }
        }
    }
}
