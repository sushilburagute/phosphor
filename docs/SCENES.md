# Adding a wallpaper

1. Add a preset to `WallpaperCatalog` in `model/WallpaperModels.kt`. Pick an immutable ID. Keep the dark ground first and the two accent colors next. Give the primary slider a concrete visual name.
2. Add the same ID to `Scene` in `model/SceneRegistry.kt`. Choose its collection and declare only the capabilities implemented by the artwork. The registry supplies the editor with the primary control (`composition`) and an optional secondary control (`depth`). Both are stored in 0…1 and centered on zero in `Frame`.
3. Add the exhaustive draw route in `render/WallpaperRenderer.kt`. Use one scene instance per renderer, release its caches from `release()`, and keep mutable paint, paths and arrays off the frame allocation path. Use the supplied 1,000-unit width and `Frame.h`. Keep clock and dock zones quiet in portrait and landscape.
4. Use `Frame.t` for animation. Use `shiftX` and `shiftY` at different depths for camera movement. Use `variation(salt)` for deterministic composition changes. Preserve the original art at seed zero. Include seed, size and palette in cache keys when they affect baked geometry or color.
5. Keep the software path complete. On Android 13+ hardware surfaces, an optional `SceneShaders` pass may add detail. Each AGSL program needs a matching branch in `shaderSource`. The live engine skips passes under thermal pressure, in Saver and at low detail. Exports and software previews retain the Canvas art.
6. Build depth with the kit in `render/Depth3d.kt`: `Camera3` projects, `Light3` shades a normal, `Surface3` draws a lit mesh, `ReliefBuffer` holds small per-pixel lighting and `Bokeh` blurs points by distance. Keep one light direction per scene. Bake heavy relief once with `bakeRows`, because the first frame waits for it on the main thread.
7. Use `Frame.audio(band)` for optional music response. Silent or unavailable input yields zero. Never open a capture session from a scene. Scale expensive particle counts by `Frame.detail` and avoid starting a timer, sensor or device listener in the renderer.

## Checks

Run `./gradlew :app:testDebugUnitTest :app:lintDebug`. The registry test checks routing and controls. The engine tests exercise shader compilation, software fallback, variation, power and contrast. The renderer suite checks readable artwork at multiple sizes.

Compare the new scene with its inspiration in `ref-img/`. Inspect the editor, Android picker, launcher and an exported frame. Check wake, settle, Saver, motion disabled, extreme sliders and palette changes. Test actual shader output on a hardware Android 13+ surface. Unit tests cannot establish frame time, GPU driver compatibility or battery life on a phone.

Retire IDs through `WallpaperCatalog.retired` so older looks and schedules have a stable fallback. Never recycle a removed ID.
