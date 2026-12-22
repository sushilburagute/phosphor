package dev.sush.phosphor.model

/** Each family is drawn locally; procedural artwork never needs a network connection. */
enum class WallpaperKind { ORBIT, AURORA, ASCII, GRADIENT, GLASS, ABSTRACT, TEXTURE, IMAGE }

/** A palette is a dark ground followed by two accents. The ground keeps launcher labels readable. */
data class WallpaperPreset(
    val id: String,
    val controlLabel: String,
    val name: String,
    val description: String,
    val kind: WallpaperKind,
    val colors: List<Int>,
)

enum class ScenePalette(val label: String, val colors: List<Int>? = null) {
    ORIGINAL("Original"),
    LAGOON("Lagoon", listOf(0xFF041419.toInt(), 0xFF62CFBB.toInt(), 0xFF739FF4.toInt())),
    EMBER("Ember", listOf(0xFF160A13.toInt(), 0xFFF29B62.toInt(), 0xFFD96BA6.toInt())),
    CUSTOM("Custom"),
}

enum class Lighting { ORIGINAL, DAYLIGHT, SYSTEM }
enum class Playback { CONTINUOUS, SETTLE, UNLOCK }

data class WallpaperSettings(
    val presetId: String = "orbit-exposure",
    val speed: Float = 0.5f,
    val intensity: Float = 0.6f,
    val parallax: Boolean = true,
    val fps: Int = 30,
    val darken: Float = 0f,
    val imagePath: String? = null,
    val reducedMotion: Boolean = false,
    val wakeReveal: Boolean = true,
    val lowBatteryMode: Boolean = true,
    val unlockAnimation: Boolean = true,
    val imageFocusX: Float = 0.5f,
    val imageFocusY: Float = 0.5f,
    val tiltParallax: Boolean = false,
    val composition: Float = 0.5f,
    val palette: ScenePalette = ScenePalette.ORIGINAL,
    val musicReactive: Boolean = false,
    val customColors: List<Int> = WallpaperCatalog.find(presetId).colors,
    val customColorCount: Int = 3,
    val seed: Int = 0,
    val lighting: Lighting = Lighting.ORIGINAL,
    val playback: Playback = Playback.CONTINUOUS,
    val touch: Boolean = false,
    val weather: Boolean = false,
    val liveColors: Boolean = true,
    val shadeTop: Float = 0f,
    val gpuEffects: Boolean = false,
    val adaptiveContrast: Boolean = false,
    val seasonal: Boolean = false,
    val chargingGlow: Boolean = false,
    val batteryReactive: Boolean = false,
    val solarLighting: Boolean = false,
    val depth: Float = .5f,
    val photoDepth: Boolean = false,
    val studioLayers: Int = 0,
    val shadeBottom: Float = 0f,
    val shadeWidgets: Float = 0f,
) {
    val colorCount: Int = if (palette == ScenePalette.CUSTOM && customColors.size == 3 &&
        customColorCount in 1..3) customColorCount else 3

    // A one-color look uses the first accent. Two-color looks map shadows to slot 0 and
    // highlights to slot 1. Keep the third slot intact so switching counts is reversible.
    private val tones = when (colorCount) {
        1 -> monochrome(customColors[1])
        2 -> if (customColors[0] == customColors[1]) monochrome(customColors[1])
             else listOf(customColors[0], customColors[1], customColors[1])
        else -> null
    }

    fun paletteSlots(preset: WallpaperPreset): List<Int> = when (palette) {
        ScenePalette.CUSTOM -> customColors.takeIf { it.size == 3 } ?: preset.colors
        else -> palette.colors ?: preset.colors
    }

    fun selectedColors(preset: WallpaperPreset): List<Int> = when (colorCount) {
        1 -> listOf(customColors[1])
        2 -> customColors.take(2)
        else -> paletteSlots(preset)
    }

    fun resolvedColors(preset: WallpaperPreset): List<Int> = tones ?: paletteSlots(preset)
}

private fun monochrome(color: Int): List<Int> {
    val red = (color ushr 16) and 255
    val green = (color ushr 8) and 255
    val blue = color and 255
    val peak = maxOf(red, green, blue)
    // An ink-black selection still needs graphite highlights to show the surface.
    fun highlight(channel: Int) = if (peak == 0) 112 else channel * maxOf(112, peak) / peak
    val shadow = 0xFF000000.toInt() or ((red / 18) shl 16) or ((green / 18) shl 8) or (blue / 18)
    val light = 0xFF000000.toInt() or (highlight(red) shl 16) or (highlight(green) shl 8) or highlight(blue)
    return listOf(shadow, light, light)
}

/** Stable IDs are persisted by the app and used by the live wallpaper service. */
object WallpaperCatalog {
    val presets: List<WallpaperPreset> = listOf(
        WallpaperPreset(
            "orbit-exposure", "Horizon height", "Long exposure",
            "Blue and ember star trails circle the pole above lit mountains and their reflection in a rippling lake.",
            WallpaperKind.ORBIT,
            listOf(0xFF010308.toInt(), 0xFF559DFF.toInt(), 0xFFFF5933.toInt()),
        ),
        WallpaperPreset(
            "orbit-threshold", "Bowl height", "Threshold",
            "A lone figure stands before a bowl of light that rises dot by dot from a blazing horizon.",
            WallpaperKind.ORBIT,
            listOf(0xFF010207.toInt(), 0xFF73AAFA.toInt(), 0xFFFF6A4B.toInt()),
        ),
        WallpaperPreset(
            "orbit-ringfall", "Ring angle", "Ringfall",
            "A lone walker crosses the white-hot edge of a ring world whose far side curls overhead like a wave.",
            WallpaperKind.ORBIT,
            listOf(0xFF020409.toInt(), 0xFF488CF0.toInt(), 0xFFFF502C.toInt()),
        ),
        WallpaperPreset(
            "orbit-first-light", "Sun position", "First light",
            "The sun breaks over a turning Earth. Clouds catch its first light while cities still glow on the night side.",
            WallpaperKind.ORBIT,
            listOf(0xFF010307.toInt(), 0xFF459BF5.toInt(), 0xFFFFB16B.toInt()),
        ),
        WallpaperPreset(
            "orbit-nebula", "Dust cloud height", "Veil nebula",
            "Pillars of copper dust rise in front of blue gas. The star behind them lights their eroded edges.",
            WallpaperKind.ORBIT,
            listOf(0xFF02040A.toInt(), 0xFF56C2F5.toInt(), 0xFFF0A477.toInt()),
        ),
        WallpaperPreset(
            "orbit-event-horizon", "Eclipse size", "Event horizon",
            "A black disc hangs over a sea of clouds. Its burning rim lights their crests from behind.",
            WallpaperKind.ORBIT,
            listOf(0xFF03040E.toInt(), 0xFF6A8CF0.toInt(), 0xFFFF4A2C.toInt()),
        ),
        WallpaperPreset(
            "orbit-skyline", "Ring sweep", "Ringlight city",
            "A great ring of light sweeps low over a sleeping city and scatters across its bay.",
            WallpaperKind.ORBIT,
            listOf(0xFF010309.toInt(), 0xFF5F9CF5.toInt(), 0xFFFF4526.toInt()),
        ),
        WallpaperPreset(
            "aurora-veil", "Curtain width", "Northern veil", "Folded curtains of aurora hang over a fjord. Their light moves across the snow and reflects in the water.",
            WallpaperKind.AURORA,
            listOf(0xFF031218.toInt(), 0xFF80E6D4.toInt(), 0xFF249AAA.toInt()),
        ),
        WallpaperPreset(
            "aurora-solstice", "Ray spread", "Solstice", "A low sun sends shafts of light past terraced ridges and long shadows across the plain.",
            WallpaperKind.AURORA,
            listOf(0xFF0D0820.toInt(), 0xFFE74A94.toInt(), 0xFFFF9C43.toInt()),
        ),
        WallpaperPreset(
            "ascii-signal", "Beam position", "Signal bloom", "A beam of light rushes out of the distance, resolved into sheets of characters.",
            WallpaperKind.ASCII,
            listOf(0xFF03070D.toInt(), 0xFF6FC8FF.toInt(), 0xFFFF5E6C.toInt()),
        ),
        WallpaperPreset(
            "gradient-daybreak", "Halftone spacing", "Daybreak", "A hidden sun lights banks of cumulus from below, printed in a halftone that swells with the light.",
            WallpaperKind.GRADIENT,
            listOf(0xFF170B1C.toInt(), 0xFFFF7A5C.toInt(), 0xFFD24D9B.toInt()),
        ),
        WallpaperPreset(
            "gradient-tide", "Pool height", "Low tide", "Blue-hour swells roll toward a turquoise pool, with light through their crests.",
            WallpaperKind.GRADIENT,
            listOf(0xFF04101E.toInt(), 0xFF2FC4C0.toInt(), 0xFF4A62E0.toInt()),
        ),
        WallpaperPreset(
            "glass-prism", "Rib spacing", "Fluted glass", "A glowing bar and two spheres drift behind ribbed glass. Each rib bends them and splits their edges into color.",
            WallpaperKind.GLASS,
            listOf(0xFF0D0718.toInt(), 0xFFFFA865.toInt(), 0xFF8740C6.toInt()),
        ),
        WallpaperPreset(
            "texture-basalt", "Light direction", "Basalt", "Warm light rises from a basalt gorge while a cool mineral sheen sweeps across its broken columns.",
            WallpaperKind.TEXTURE,
            listOf(0xFF02060B.toInt(), 0xFF54C9D5.toInt(), 0xFFFF7844.toInt()),
        ),
        WallpaperPreset(
            "ascii-echo", "Trace height", "Echo trace", "A phosphor sweep leaves a landscape of character ridges that recede to the horizon.",
            WallpaperKind.ASCII, listOf(0xFF080611.toInt(), 0xFFE187AC.toInt(), 0xFF8785DF.toInt()),
        ),
        WallpaperPreset(
            "texture-satin", "Fold depth", "Folded satin", "Heavy folds of mulberry satin roll toward a soft light and fall away into shadow.",
            WallpaperKind.TEXTURE, listOf(0xFF100A16.toInt(), 0xFFC383AD.toInt(), 0xFFEDA875.toInt()),
        ),
        WallpaperPreset(
            "texture-pixel-weave", "Pixel spacing", "Pixel weave",
            "Two folded bands of square pixels catch the light. A few glints slip from one cell to the next.",
            WallpaperKind.TEXTURE, listOf(0xFF030405.toInt(), 0xFF92979C.toInt(), 0xFFE6E6E1.toInt()),
        ),
        WallpaperPreset(
            "texture-topography", "Contour spacing", "Topography",
            "Survey lines wrap a lit model of a mountain pass while a pulse of light travels through it.",
            WallpaperKind.TEXTURE, listOf(0xFF020C11.toInt(), 0xFF61E2CA.toInt(), 0xFFFCC793.toInt()),
        ),
        WallpaperPreset(
            "gradient-silk", "Twist", "Silk",
            "Two translucent ribbons of sea green and periwinkle silk twist around each other into the distance.",
            WallpaperKind.GRADIENT, listOf(0xFF021118.toInt(), 0xFF60F3D2.toInt(), 0xFF6590EA.toInt()),
        ),
        WallpaperPreset(
            "abstract-bloom", "Bell size", "Bioluminescence",
            "Translucent jellies pulse at different depths, trailing threads of blue and violet light.",
            WallpaperKind.ABSTRACT, listOf(0xFF01061A.toInt(), 0xFF38E7FF.toInt(), 0xFFB16AFF.toInt()),
        ),
        WallpaperPreset(
            "orbit-starfall", "Meteor angle", "Starfall",
            "Meteors fall past a river of starlight and light the snow on three mountain ranges.",
            WallpaperKind.ORBIT, listOf(0xFF010417.toInt(), 0xFF7296FF.toInt(), 0xFFFFB88B.toInt()),
        ),
        WallpaperPreset(
            "texture-halftone", "Dot spacing", "Halftone",
            "Two waves of ink roll over each other on black paper. The light on each sets the size of its dots.",
            WallpaperKind.TEXTURE, listOf(0xFF090412.toInt(), 0xFFFF5574.toInt(), 0xFF9582FF.toInt()),
        ),
        WallpaperPreset(
            "gradient-leak", "Film exposure", "Light leak",
            "Sheets of film fan out from an apricot burn, and their cut edges split the light into color.",
            WallpaperKind.GRADIENT, listOf(0xFF110515.toInt(), 0xFFFF392F.toInt(), 0xFFFFBD75.toInt()),
        ),
        WallpaperPreset(
            "image-custom", "Floating lights", "Your own frame", "Bring a photo to life with gentle drift and floating light.",
            WallpaperKind.IMAGE,
            listOf(0xFF0E1A26.toInt(), 0xFF97BCDB.toInt(), 0xFFE4B59B.toInt()),
        ),
    )

    val retired = setOf("orbit-lens", "orbit-eclipse", "glass-spectrum", "glass-caustics",
        "abstract-ribbon", "abstract-orbit", "abstract-ferrofluid")

    fun find(id: String): WallpaperPreset = presets.firstOrNull { it.id == id } ?: presets.first()
}
