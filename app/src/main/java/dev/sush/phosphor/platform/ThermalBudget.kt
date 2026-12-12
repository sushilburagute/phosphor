package dev.sush.phosphor.platform

import android.os.PowerManager
import androidx.annotation.RequiresApi

internal enum class ThermalBudget(val density: Float) {
    NORMAL(1f), WARM(.72f), HOT(.48f), CRITICAL(.3f);

    fun apply(profile: WallpaperPowerProfile) = when (this) {
        NORMAL -> profile
        WARM -> profile.copy(fps = minOf(profile.fps, 30))
        HOT -> WallpaperPowerProfile(minOf(profile.fps, 15), minOf(profile.motionScale, .45f), true)
        CRITICAL -> WallpaperPowerProfile(15, 0f, true)
    }

    companion object {
        fun forStatus(status: Int) = when {
            status >= PowerManager.THERMAL_STATUS_CRITICAL -> CRITICAL
            status >= PowerManager.THERMAL_STATUS_SEVERE -> HOT
            status >= PowerManager.THERMAL_STATUS_MODERATE -> WARM
            else -> NORMAL
        }
    }
}

/** Keep Android 10 listener types out of the engine on Android 8 and 9. */
@RequiresApi(29)
internal class ThermalMonitor(private val power: PowerManager, changed: (ThermalBudget) -> Unit) {
    private var active = false
    private val listener = PowerManager.OnThermalStatusChangedListener {
        if (active) changed(ThermalBudget.forStatus(it))
    }

    fun watch(visible: Boolean) {
        if (visible == active) return
        active = visible
        if (active) power.addThermalStatusListener(listener) else power.removeThermalStatusListener(listener)
    }
}
