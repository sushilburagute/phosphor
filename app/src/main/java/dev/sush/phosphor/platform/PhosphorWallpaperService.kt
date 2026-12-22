package dev.sush.phosphor.platform

import android.animation.ValueAnimator
import android.view.MotionEvent
import dev.sush.phosphor.model.Lighting
import kotlinx.coroutines.*
import android.app.KeyguardManager
import android.app.WallpaperColors
import android.app.wallpaper.WallpaperDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.database.ContentObserver
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.SurfaceHolder
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import dev.sush.phosphor.model.ScenePalette
import dev.sush.phosphor.model.WallpaperCatalog
import dev.sush.phosphor.model.WallpaperSettings
import dev.sush.phosphor.render.LiveRenderQuality
import dev.sush.phosphor.render.RenderKit
import dev.sush.phosphor.render.WallpaperFrameScheduler
import dev.sush.phosphor.render.WallpaperRenderer

class PhosphorWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = PhosphorEngine()

    /** Each engine owns its renderer: the picker and the active wallpaper can coexist. */
    private inner class PhosphorEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val renderer = WallpaperRenderer(cacheOrbitBands = true)
        private val quality = LiveRenderQuality()
        private val store = SettingsStore(this@PhosphorWallpaperService)
        private val powerManager = getSystemService(PowerManager::class.java)
        private var thermal = ThermalBudget.NORMAL
        private val monitor = if (Build.VERSION.SDK_INT >= 29) ThermalMonitor(powerManager) { budget ->
            if (!destroyed && thermal != budget) {
                thermal = budget
                restartFrames()
            }
        } else null
        private val keyguard = getSystemService(KeyguardManager::class.java)
        private val lockReveal = WallpaperReveal()
        private var settings = WallpaperSettings()
        private var battery = WallpaperBatteryState()
        private var surfaceReady = false
        private var touchEnabled = false
        private var visible = false
        private var destroyed = false
        private var screenInteractive = powerManager.isInteractive
        private var systemSaver = powerManager.isPowerSaveMode
        private var keyguardLocked = keyguard.isKeyguardLocked
        private val ambient: Boolean get() = !screenInteractive
        private var receiverRegistered = false
        private var animationObserverRegistered = false
        private var pendingWake = !screenInteractive
        private var userPresent = false
        private var profile = WallpaperPowerPolicy.resolve(settings, systemSaver, battery.percent, battery.charging)
        private var frameSettings = settings.copy(speed = 1f)
        private var preset = WallpaperCatalog.find(settings.presetId)
        private var hardwareCanvas = true
        private var width = 1
        private var height = 1
        private val playback = PlaybackWindow()
        private var outgoing: WallpaperSettings? = null
        private var fadeAt = 0L
        private val weatherScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var weatherJob: Job? = null
        private val weatherPrefs = getSharedPreferences("weather", Context.MODE_PRIVATE)
        private val weatherListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "coords" || key == "city" || key == null) restartFrames()
        }

        private fun syncWeather() {
            weatherJob?.cancel()
            renderer.effects.weatherCode = if (settings.weather) Weather.cached(this@PhosphorWallpaperService) else null
            if (!settings.weather || !visible || !surfaceReady || ambient || profile.energySaving || destroyed ||
                Weather.city(this@PhosphorWallpaperService) == null) return
            weatherJob = weatherScope.launch {
                while (isActive) {
                    val next = withContext(Dispatchers.IO) { Weather.refresh(this@PhosphorWallpaperService) }
                    if (next != renderer.effects.weatherCode) {
                        renderer.effects.weatherCode = next
                        requestFrame()
                    }
                    delay(3600000L)
                }
            }
        }

        private val relight = Runnable { requestFrame() }
        private var phase = 0f
        private var lastFrame = 0L
        private var revealStart = -1L
        private val pageMotion = WallpaperPageMotion()
        private val music = EchoMusicInput()
        private val tilt = WallpaperTilt(this@PhosphorWallpaperService)
        private var drawnTiltX = 0f
        private var drawnTiltY = 0f
        private var drawnScrollX = 0f
        private var drawnScrollY = 0f
        private var drawnDetail = 1f
        private var cachedColors: WallpaperColors? = null
        private val frames = WallpaperFrameScheduler { drawFrame() }
        private val colorUpdate = Runnable { if (!destroyed) notifyColorsChanged() }
        private val libraryPrefs = getSharedPreferences("phosphor_ui", Context.MODE_PRIVATE)
        private val rotate = Runnable { refreshRotation() }
        private val rotationListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "rotation" || key == "saved_looks" || key == "lock_look") {
                refreshRotation()
                refreshSettings()
            }
        }
        private val settingsListener: () -> Unit = { refreshSettings() }
        private val animationObserver = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) { restartFrames() }
        }
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_BATTERY_CHANGED) refreshDeviceState()
                when (intent?.action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        val previous = battery
                        battery = WallpaperPowerPolicy.fromIntent(intent)
                        if (profile == resolvePowerProfile()) {
                            if ((settings.chargingGlow && previous.charging != battery.charging) ||
                                (settings.batteryReactive && previous != battery)) {
                                updateBatteryEffects()
                                requestFrame()
                            }
                            return
                        }
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        playback.lock()
                        screenInteractive = false
                        pendingWake = true
                        userPresent = false
                        lockReveal.transitionTo(locked = true, animate = false, now = SystemClock.uptimeMillis())
                    }
                    // Wake: the artwork ignites from its ground, if the person wants that.
                    Intent.ACTION_SCREEN_ON -> { screenInteractive = true; pendingWake = true; userPresent = false }
                    Intent.ACTION_USER_PRESENT -> {
                        userPresent = true
                        playback.unlock(SystemClock.uptimeMillis())
                    }
                }
                when (intent?.action) {
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED -> refreshRotation()
                }
                refreshSettings()
                restartFrames()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            weatherPrefs.registerOnSharedPreferenceChangeListener(weatherListener)
            setOffsetNotificationsEnabled(true)
            settings = currentSettings()
            store.addListener(settingsListener, preview = isPreview)
            if (!isPreview) {
                store.observeRotation(rotationListener)
                libraryPrefs.registerOnSharedPreferenceChangeListener(rotationListener)
            }
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_BATTERY_CHANGED)
            }
            val sticky = if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(receiver, filter)
            }
            battery = WallpaperPowerPolicy.fromIntent(sticky)
            receiverRegistered = true
            contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, animationObserver,
            )
            animationObserverRegistered = true
            restartFrames()
        }

        private fun currentSettings(): WallpaperSettings {
            if (isPreview) return store.loadPreview()
            val home = store.load()
            val id = libraryPrefs.getString("lock_look", null)
            if (isLocked() && id != null) {
                return SavedLooks(libraryPrefs).load(home).find { it.id == id && it.settings.presetId !in WallpaperCatalog.retired }?.settings ?: home
            }
            return home
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (!visible || !motionEnabled() || !settings.touch || profile.energySaving || isLocked()) return
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
                val now = SystemClock.uptimeMillis()
                renderer.effects.ripple(event.x / width, event.y / height, now)
                if (settings.playback == dev.sush.phosphor.model.Playback.SETTLE) {
                    val resting = playback.scale(settings.playback, now) == 0f
                    playback.show(now)
                    if (resting) restartFrames()
                }
                requestFrame()
            }
        }

        private fun refreshRotation() {
            handler.removeCallbacks(rotate)
            if (isPreview || destroyed || !visible || !surfaceReady || !screenInteractive) return
            val slot = store.currentSlot() ?: return
            val previous = settings
            val previousFrame = frameSettings
            val spareCapacity = quality.scale >= .72f && thermal == ThermalBudget.NORMAL
            store.applySlot(slot)
            if (spareCapacity && previous != settings && lastFrame == 0L && !isLocked() && motionEnabled() &&
                !previous.reducedMotion && !profile.energySaving && previous.imagePath == null && settings.imagePath == null) {
                outgoing = previousFrame
                fadeAt = SystemClock.uptimeMillis()
            }
            handler.postDelayed(rotate, (slot.endsAt - System.currentTimeMillis()).coerceAtLeast(1L))
        }

        private fun invalidateColors() {
            cachedColors = null
            handler.removeCallbacks(colorUpdate)
            handler.postDelayed(colorUpdate, 500)
        }

        private fun refreshSettings() {
            if (destroyed) {
                return
            }
            val next = currentSettings()
            if (settings == next) return
            outgoing = null
            val paletteChanged = settings.seed != next.seed || settings.lighting != next.lighting ||
                settings.depth != next.depth || settings.studioLayers != next.studioLayers ||
                settings.adaptiveContrast != next.adaptiveContrast || settings.seasonal != next.seasonal ||
                settings.solarLighting != next.solarLighting ||
                settings.shadeTop != next.shadeTop || settings.shadeBottom != next.shadeBottom ||
                settings.shadeWidgets != next.shadeWidgets || settings.presetId != next.presetId || settings.imagePath != next.imagePath ||
                settings.imageFocusX != next.imageFocusX || settings.imageFocusY != next.imageFocusY ||
                settings.darken != next.darken || settings.intensity != next.intensity ||
                settings.composition != next.composition || settings.palette != next.palette ||
                settings.customColors != next.customColors || settings.colorCount != next.colorCount
            if (settings.presetId != next.presetId || settings.imagePath != next.imagePath) resetQuality()
            settings = next
            if (paletteChanged) invalidateColors()
            restartFrames()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            if (visible && !this.visible) playback.show(SystemClock.uptimeMillis())
            this.visible = visible
            if (Build.VERSION.SDK_INT >= 29) monitor?.watch(visible && !destroyed)
            if (visible) {
                refreshDeviceState()
                refreshSettings()
            } else outgoing = null
            refreshRotation()
            restartFrames()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            resetQuality()
            surfaceReady = true
            refreshRotation()
            restartFrames()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            resetQuality()
            this.width = width.coerceAtLeast(1)
            this.height = height.coerceAtLeast(1)
            surfaceReady = true
            restartFrames()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            drawFrame(force = true)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            weatherJob?.cancel()
            handler.removeCallbacks(relight)
            music.stop()
            renderer.musicSpectrum = null
            handler.removeCallbacks(rotate)
            tilt.stop()
            frames.stop()
            lastFrame = 0L
            super.onSurfaceDestroyed(holder)
        }

        override fun onOffsetsChanged(
            xOffset: Float, yOffset: Float, xOffsetStep: Float, yOffsetStep: Float,
            xPixelOffset: Int, yPixelOffset: Int,
        ) {
            val nextX = pageOffset(xOffset)
            // Many launchers supply a fixed zero for an unsupported vertical axis.
            val nextY = if (yOffsetStep > 0f || yPixelOffset != 0) pageOffset(yOffset) else 0f
            val animate = visible && surfaceReady && settings.parallax && motionEnabled() && profile.motionScale > 0f
            if (pageMotion.moveTo(nextX, nextY, SystemClock.uptimeMillis(), animate) && animate) requestFrame()
        }

        private fun motionEnabled() = !frameSettings.reducedMotion && !ambient

        private fun refreshDeviceState() {
            screenInteractive = powerManager.isInteractive
            systemSaver = powerManager.isPowerSaveMode
            keyguardLocked = keyguard.isKeyguardLocked
        }

        private fun isLocked(): Boolean = !isPreview && (ambient || (!userPresent && keyguardLocked))

        private fun resolvePowerProfile() = thermal.apply(WallpaperPowerPolicy.resolve(
            settings, systemSaver, battery.percent, battery.charging, locked = isLocked(),
        ))

        private fun updateBatteryEffects() {
            renderer.effects.batteryPercent = battery.percent
            renderer.effects.charging = battery.charging
        }

        // The camera moves toward the next launcher page, so objects move in the opposite direction.
        private fun pageOffset(value: Float): Float =
            if (value in 0f..1f) 1f - 2f * value else 0f

        private fun resetQuality() {
            quality.reset()
            drawnDetail = 1f
        }

        private fun restartFrames() {
            pageMotion.finish()
            quality.restartSampling()
            // Configuration and power broadcasts refresh these values outside the draw loop.
            profile = resolvePowerProfile()
            updateBatteryEffects()
            renderer.effects.coordinates = if (settings.solarLighting || settings.seasonal) {
                Weather.coordinates(this@PhosphorWallpaperService)
            } else null
            syncWeather()
            preset = WallpaperCatalog.find(settings.presetId)
            frameSettings = settings.copy(
                speed = 1f, // phase already includes the chosen speed and battery policy
                gpuEffects = settings.gpuEffects && thermal == ThermalBudget.NORMAL && !profile.energySaving,
                reducedMotion = settings.reducedMotion || !ValueAnimator.areAnimatorsEnabled(),
                darken = if (ambient) maxOf(settings.darken, 0.65f) else settings.darken,
            )
            if (profile.energySaving || !settings.wakeReveal || !motionEnabled()) revealStart = -1L
            // Updating window flags can synchronously recreate the surface on Android 16.
            // Record the transition before re-entering the framework.
            val wantsTouch = settings.touch && motionEnabled() && !profile.energySaving
            if (touchEnabled != wantsTouch) {
                touchEnabled = wantsTouch
                setTouchEventsEnabled(wantsTouch)
            }
            handler.removeCallbacks(relight)
            val running = isPreview || playback.scale(settings.playback, SystemClock.uptimeMillis()) > 0f
            music.update(this@PhosphorWallpaperService, running && visible && surfaceReady && !destroyed && motionEnabled() && settings.allowsMusic(profile))
            if (running && visible && surfaceReady && !destroyed && motionEnabled() && settings.allowsTilt(profile)) {
                @Suppress("DEPRECATION")
                val display = when {
                    Build.VERSION.SDK_INT >= 30 -> displayContext?.display
                    Build.VERSION.SDK_INT == 29 -> displayContext?.getSystemService(WindowManager::class.java)?.defaultDisplay
                    else -> getSystemService(WindowManager::class.java).defaultDisplay
                }
                tilt.start(display)
            } else {
                tilt.stop()
            }
            frames.stop()
            lastFrame = 0L
            requestFrame()
        }

        /** Launcher offset changes share the same frame budget as the ambient motion. */
        private fun requestFrame() {
            if (visible && surfaceReady && !destroyed && !ambient) {
                val slow = !isPreview && playback.scale(settings.playback, SystemClock.uptimeMillis()) < .5f
                frames.request(if (slow) minOf(15, profile.fps) else quality.fps(profile.fps))
            }
        }

        private fun reveal(now: Long): Float {
            if (revealStart < 0) return 1f
            val progress = (now - revealStart) / REVEAL_MS.toFloat()
            if (progress >= 1f) { revealStart = -1; return 1f }
            return progress.coerceAtLeast(0f)
        }

        private fun drawFrame(force: Boolean = false) {
            frames.onFrame()
            if (destroyed || !surfaceReady || ((!visible || ambient) && !force)) return
            val now = SystemClock.uptimeMillis()
            val motion = motionEnabled() && profile.motionScale > 0f
            val delta = if (lastFrame == 0L) 0f else (now - lastFrame).coerceIn(0L, 100L) / 1000f
            val rate = if (isPreview) 1f else playback.scale(settings.playback, now)
            if (motion) phase += delta * settings.speed * profile.motionScale * rate
            if (rate == 0f) {
                music.stop()
                tilt.stop()
            }
            if (!motion || profile.energySaving || thermal != ThermalBudget.NORMAL ||
                quality.scale < .72f || now - fadeAt >= FADE_MS) outgoing = null
            lastFrame = now
            if (visible) {
                lockReveal.transitionTo(isLocked(), settings.unlockAnimation && motion && !profile.energySaving,
                    now, wake = pendingWake && !ambient)
                if (pendingWake && !ambient) {
                    if (settings.wakeReveal && motion && !profile.energySaving) revealStart = now
                    pendingWake = false
                }
            }
            val reveal = if (motion && settings.wakeReveal) reveal(now) else 1f
            if (motion) {
                pageMotion.advance(now)
                drawnScrollX = pageMotion.x
                drawnScrollY = pageMotion.y
                drawnTiltX = tilt.x * rate
                drawnTiltY = tilt.y * rate
            }
            val animating = motion && settings.speed > 0f && rate > 0f
            val revealing = motion && (reveal < 1f || lockReveal.isRunning(now))
            val detail = minOf(thermal.density, when {
                frameSettings.reducedMotion || settings.speed == 0f -> 1f
                profile.motionScale == 0f -> drawnDetail
                profile.energySaving -> minOf(quality.scale, 0.48f)
                else -> quality.scale
            })
            val sample = visible && animating && !force
            val start = if (sample) SystemClock.elapsedRealtimeNanos() else 0L
            var drawn = false
            var canvas: Canvas? = null
            try {
                if (!surfaceHolder.surface.isValid) return
                canvas = lock()
                if (canvas != null) {
                    renderer.musicSpectrum = music.current(now)
                    val layer = outgoing?.let { old ->
                        renderer.draw(canvas, width, height, phase, WallpaperCatalog.find(old.presetId), old,
                            drawnScrollX, drawnScrollY, detailScale = detail, tiltX = drawnTiltX, tiltY = drawnTiltY)
                        canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(),
                            (RenderKit.smooth((now - fadeAt) / FADE_MS.toFloat()) * 255).toInt())
                    }
                    renderer.draw(
                        canvas, width, height, phase,
                        preset, frameSettings,
                        drawnScrollX, drawnScrollY,
                        reveal = reveal,
                        unlockReveal = lockReveal.value(now),
                        detailScale = detail,
                        tiltX = drawnTiltX, tiltY = drawnTiltY,
                    )
                    if (layer != null) canvas.restoreToCount(layer)
                    drawn = true
                }
            } catch (error: IllegalStateException) {
                Log.w("Phosphor", "Wallpaper surface changed while drawing", error)
            } catch (error: IllegalArgumentException) {
                Log.w("Phosphor", "Wallpaper surface is no longer available", error)
            } finally {
                if (canvas != null) {
                    try {
                        surfaceHolder.unlockCanvasAndPost(canvas)
                        if (drawn) {
                            drawnDetail = detail
                            if (sample) quality.posted(start, SystemClock.elapsedRealtimeNanos(),
                                if (rate < .5f) minOf(15, profile.fps) else quality.fps(profile.fps))
                        }
                    } catch (_: IllegalStateException) {
                        // A surface can be removed between acquiring and posting its canvas.
                    } catch (_: IllegalArgumentException) {
                        // The system owns the surface lifetime.
                    }
                }
            }
            if (animating || revealing || outgoing != null || (motion && settings.parallax && pageMotion.moving) ||
                (motion && settings.touch && !profile.energySaving && renderer.effects.moving(now))) {
                requestFrame()
            } else if (visible && !ambient && (settings.lighting == Lighting.DAYLIGHT ||
                settings.solarLighting || settings.seasonal) && !profile.energySaving) {
                handler.removeCallbacks(relight)
                handler.postDelayed(relight, 60000L - System.currentTimeMillis() % 60000L)
            }
        }

        /** The GPU canvas is far cheaper for thousands of strokes; fall back once if refused. */
        private fun lock(): Canvas? {
            if (hardwareCanvas) {
                try {
                    return surfaceHolder.lockHardwareCanvas()
                } catch (error: RuntimeException) {
                    Log.w("Phosphor", "Hardware canvas unavailable; using software rendering", error)
                    hardwareCanvas = false
                }
            }
            return surfaceHolder.lockCanvas()
        }

        override fun onComputeColors(): WallpaperColors {
            cachedColors?.let { return it }
            // A stable representative frame prevents palette flicker as the animation moves.
            val bitmap = createBitmap(96, 192)
            val paletteRenderer = WallpaperRenderer()
            return try {
                paletteRenderer.draw(
                    Canvas(bitmap), bitmap.width, bitmap.height, 0f,
                    WallpaperCatalog.find(settings.presetId), settings.copy(reducedMotion = true),
                )
                val measured = WallpaperColors.fromBitmap(bitmap)
                withHints(measured).also { cachedColors = it }
            } finally {
                paletteRenderer.release()
                bitmap.recycle()
            }
        }

        /** Custom colors can have a bright background. Let Android judge their label contrast. */
        private fun withHints(measured: WallpaperColors): WallpaperColors {
            if (Build.VERSION.SDK_INT < 31 || settings.palette == ScenePalette.CUSTOM) return measured
            return hinted(measured)
        }

        @RequiresApi(31)
        private fun hinted(measured: WallpaperColors): WallpaperColors {
            return WallpaperColors(
                measured.primaryColor, measured.secondaryColor, measured.tertiaryColor,
                WallpaperColors.HINT_SUPPORTS_DARK_THEME,
            )
        }

        @RequiresApi(36)
        override fun onApplyWallpaper(which: Int): WallpaperDescription? {
            // Android 16 provides an explicit commit callback; a dismissed preview never reaches here.
            if (isPreview) store.commitPreview()
            return null
        }

        override fun onDestroy() {
            destroyed = true
            if (Build.VERSION.SDK_INT >= 29) monitor?.watch(false)
            weatherPrefs.unregisterOnSharedPreferenceChangeListener(weatherListener)
            weatherScope.cancel()
            music.stop()
            tilt.stop()
            visible = false
            frames.stop()
            handler.removeCallbacksAndMessages(null)
            store.removeListener(settingsListener)
            store.stopObservingRotation(rotationListener)
            libraryPrefs.unregisterOnSharedPreferenceChangeListener(rotationListener)
            if (receiverRegistered) unregisterReceiver(receiver)
            if (animationObserverRegistered) contentResolver.unregisterContentObserver(animationObserver)
            renderer.release()
            super.onDestroy()
        }
    }

    private companion object {
        const val REVEAL_MS = 1500L
        const val FADE_MS = 260L
    }
}
