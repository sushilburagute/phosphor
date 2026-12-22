package dev.sush.phosphor.model

/** Stable storage IDs map to typed draw routes. Keep the catalog order independent of enum order. */
enum class Scene(
    val id: String,
    val collection: String,
    val secondary: String? = null,
    val liveColorHint: String? = null,
    val supportsGpu: Boolean = false,
    val supportsMusic: Boolean = false,
) {
    EXPOSURE("orbit-exposure", "Cosmic", "Pole position", "Ember trails drift through the blue arcs."),
    THRESHOLD("orbit-threshold", "Cosmic", "Bowl width", "Warm pulses travel through the rings."),
    RINGFALL("orbit-ringfall", "Cosmic"),
    FIRST_LIGHT("orbit-first-light", "Cosmic"),
    NEBULA("orbit-nebula", "Cosmic"),
    EVENT_HORIZON("orbit-event-horizon", "Cosmic", "Cloud height"),
    SKYLINE("orbit-skyline", "Cosmic", "City lights"),
    VEIL("aurora-veil", "Atmospheric"),
    SOLSTICE("aurora-solstice", "Atmospheric", "Sun height", "Terraces shift between rose and amber.", true, true),
    SIGNAL("ascii-signal", "Digital"),
    DAYBREAK("gradient-daybreak", "Atmospheric"),
    TIDE("gradient-tide", "Atmospheric"),
    PRISM("glass-prism", "Abstract"),
    BASALT("texture-basalt", "Geological", "Mineral sheen", "Light sweeps from cool slate to copper.", true, true),
    ECHO("ascii-echo", "Digital", supportsMusic = true),
    SATIN("texture-satin", "Abstract"),
    PIXELS("texture-pixel-weave", "Digital"),
    TOPOGRAPHY("texture-topography", "Geological"),
    SILK("gradient-silk", "Abstract"),
    BLOOM("abstract-bloom", "Atmospheric"),
    STARFALL("orbit-starfall", "Cosmic", "Trail length", "Meteor tails and mountain haze warm together.", true, true),
    HALFTONE("texture-halftone", "Digital"),
    LEAK("gradient-leak", "Abstract"),
    PHOTO("image-custom", "Photography", "Camera travel"),
}

class SceneControl internal constructor(val label: String, private val secondary: Boolean = false) {
    fun read(settings: WallpaperSettings) = if (secondary) settings.depth else settings.composition
    fun update(settings: WallpaperSettings, value: Float): WallpaperSettings {
        val amount = if (value.isFinite()) value.coerceIn(0f, 1f) else .5f
        return if (secondary) settings.copy(depth = amount) else settings.copy(composition = amount)
    }
}

class SceneSpec internal constructor(val preset: WallpaperPreset, val scene: Scene) {
    val collections = setOf(scene.collection)
    val supportsGpu = scene.supportsGpu
    val supportsMusic = scene.supportsMusic
    val liveColorHint = scene.liveColorHint
    val controls = buildList {
        add(SceneControl(preset.controlLabel))
        scene.secondary?.let { add(SceneControl(it, secondary = true)) }
    }
}

object SceneRegistry {
    private val routes = Scene.entries.associateBy { it.id }
    val all = WallpaperCatalog.presets.map { SceneSpec(it, routes.getValue(it.id)) }
    private val byId = all.associateBy { it.preset.id }
    fun spec(id: String): SceneSpec = byId[id] ?: all.first()
}
