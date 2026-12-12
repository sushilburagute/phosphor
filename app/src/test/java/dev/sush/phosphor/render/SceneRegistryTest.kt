package dev.sush.phosphor.render

import android.os.PowerManager
import dev.sush.phosphor.model.Scene
import dev.sush.phosphor.model.SceneRegistry
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.model.WallpaperSettings
import dev.sush.phosphor.platform.ThermalBudget
import dev.sush.phosphor.platform.WallpaperPowerProfile
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class SceneRegistryTest {
    @Test fun catalogAndDrawRoutesAreOneToOne() {
        assertEquals(WallpaperCatalog.presets, SceneRegistry.all.map { it.preset })
        assertEquals(Scene.entries.size, SceneRegistry.all.size)
        assertEquals(Scene.entries.toSet(), SceneRegistry.all.map { it.scene }.toSet())
        assertEquals(SceneRegistry.all.first(), SceneRegistry.spec("retired"))
        for (spec in SceneRegistry.all) {
            assertEquals(spec, SceneRegistry.spec(spec.preset.id))
            val s = WallpaperSettings(spec.preset.id)
            assertEquals(spec.preset.controlLabel, spec.controls.first().label)
            for (control in spec.controls) {
                assertEquals(.8f, control.read(control.update(s, .8f)))
                assertEquals(.5f, control.read(control.update(s, Float.NaN)))
                assertEquals(1f, control.read(control.update(s, 6f)))
            }
        }
    }

    @Test fun solarLightTracksTheSelectedLongitudeAndHemisphere() {
        val noon = ZonedDateTime.parse("2026-06-21T12:00:00Z")
        assertTrue(solarAltitude(noon, 0.0, 0.0) > .9f)
        assertTrue(solarAltitude(noon, 0.0, 180.0) < -.9f)
        assertTrue(solarAltitude(noon.plusHours(12), 80.0, 0.0) > 0f)
        assertTrue(solarAltitude(noon, -80.0, 0.0) < 0f)
        assertEquals(solarAltitude(noon, 30.0, 40.0),
            solarAltitude(noon.withZoneSameInstant(java.time.ZoneId.of("Asia/Kolkata")), 30.0, 40.0))
    }

    @Test fun heatAndFramePressureOnlyLowerTheExistingBudget() {
        val full = WallpaperPowerProfile(60, 1f, false)
        val paused = WallpaperPowerProfile(15, 0f, true)
        for (budget in ThermalBudget.entries) assertEquals(paused, budget.apply(paused))
        assertEquals(30, ThermalBudget.forStatus(PowerManager.THERMAL_STATUS_MODERATE).apply(full).fps)
        assertEquals(15, ThermalBudget.forStatus(PowerManager.THERMAL_STATUS_SEVERE).apply(full).fps)
        assertEquals(paused, ThermalBudget.forStatus(PowerManager.THERMAL_STATUS_CRITICAL).apply(full))
        val quality = LiveRenderQuality()
        repeat(8) { quality.posted(it * 150000000L, it * 150000000L + 140000000L, 60) }
        assertEquals(15, quality.fps(60))
        quality.reset()
        assertEquals(60, quality.fps(60))
    }
}
