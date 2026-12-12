# Architecture

[Documentation index](README.md) · [Contributing](../CONTRIBUTING.md) · [Testing](TESTING.md)

Phosphor is a single-module Kotlin Android app. Jetpack Compose provides the app UI, while Android Canvas draws the artwork. The gallery, editor, live wallpaper service, and PNG exporter share the same renderer.

## Source map

Paths below are relative to [`app/src/main/java/dev/sush/phosphor/`](../app/src/main/java/dev/sush/phosphor).

| Area | Entry points and responsibility |
| --- | --- |
| App entry | [`MainActivity.kt`](../app/src/main/java/dev/sush/phosphor/MainActivity.kt) hosts the Compose app. |
| Models | [`model/WallpaperModels.kt`](../app/src/main/java/dev/sush/phosphor/model/WallpaperModels.kt) defines settings, scene families, and the dark preset catalog. |
| App flow | [`ui/PhosphorApp.kt`](../app/src/main/java/dev/sush/phosphor/ui/PhosphorApp.kt) coordinates navigation, favorites, drafts, and document/system picker results. |
| Screens | `ui/Gallery.kt`, `ui/Editor.kt`, and `ui/SettingsScreen.kt` provide browsing, editing, and app preferences. |
| Preview | [`ui/WallpaperPreview.kt`](../app/src/main/java/dev/sush/phosphor/ui/WallpaperPreview.kt) hosts the editor preview. [GalleryThumbnail.kt](../app/src/main/java/dev/sush/phosphor/ui/GalleryThumbnail.kt) loads stills for Explore and Saved. |
| Artwork | [`render/WallpaperRenderer.kt`](../app/src/main/java/dev/sush/phosphor/render/WallpaperRenderer.kt) resolves settings and dispatches to scene functions. `RenderKit.kt` supplies shared drawing helpers and frame inputs. |
| Motion | The renderer combines elapsed scene time and launcher offsets. `platform/WallpaperReveal.kt` tracks lock/unlock transitions. |
| Platform | [`platform/PhosphorWallpaperService.kt`](../app/src/main/java/dev/sush/phosphor/platform/PhosphorWallpaperService.kt) owns Android engines, surfaces, wallpaper colors, and lifecycle handling. |
| Persistence | [`platform/SettingsStore.kt`](../app/src/main/java/dev/sush/phosphor/platform/SettingsStore.kt) stores active and preview settings independently. |
| Files | [`ui/ImageFiles.kt`](../app/src/main/java/dev/sush/phosphor/ui/ImageFiles.kt) imports bounded private images, cleans obsolete imports, and exports PNGs. |
| Design | `ui/theme/PhosphorTheme.kt`, `ui/Components.kt`, and `ui/AppAttribution.kt` supply tokens, controls, and app-only credits. |

Other useful locations are [`app/src/test/`](../app/src/test) for JVM tests, [`app/src/main/res/`](../app/src/main/res) for resources, [`tools/store_assets.py`](../tools/store_assets.py) for store graphics, and [`version.properties`](../version.properties) for release metadata.

## Draft and active settings

`WallpaperSettings` is an immutable snapshot. `WallpaperCatalog` resolves stable preset IDs; unknown IDs fall back to the first preset. Existing IDs must remain stable or be migrated because settings and favorites persist them.

```mermaid
flowchart LR
    Explore["Preset or saved look"] --> Draft["Editor draft"]
    Draft -->|Set live wallpaper| Picker["Android picker"]
    Picker -->|Apply| Active["Active wallpaper"]
    Picker -->|Cancel| Draft
```

Android’s preview engine reads the draft. The applied engine listens to active settings. On API 36, `onApplyWallpaper` commits the draft. A successful direct picker result also commits it. Pickers with an ambiguous result leave a **Save wallpaper settings** action in the editor.

`SettingsStore` encodes and decodes settings, including bounded image focus coordinates. Active and draft settings with a retired preset ID render Long exposure with the existing tuning. `platform/SavedLooks.kt` uses the same codec for named snapshots and migrates legacy favorite IDs on first load. Saved looks retain their original preset IDs, and the gallery skips looks whose artwork is unavailable. Saved looks, app theme, dynamic color, and the latest import live in `phosphor_ui`. `LookRotation` resolves saved look IDs into local calendar intervals. A visible, interactive live engine schedules a callback for the next boundary and writes the selected snapshot and interval stamp together. Preview engines only read the draft.

## Shared rendering and ownership

`WallpaperRenderer.draw` takes a Canvas, dimensions, time, a preset, settings, launcher offsets, and reveal progress. Scenes build procedural artwork from these inputs. The image renderer positions the selected source point within a crop that reserves space for movement.

Each live wallpaper engine owns its renderer, elapsed phase, and launcher offsets. The system preview and applied wallpaper can render independently.

The editor draws live frames in a View. Gallery tiles share a byte-limited bitmap cache keyed by preset, settings, and thumbnail size. A single background worker renders cache misses. One centered tile can animate at 15 fps for six seconds after scrolling stops. Its preview disables tilt and audio sampling. Exports use a temporary renderer. The MP4 encoder writes a four-second forward and reverse animation to a temporary file before copying it to the document provider.

## Scheduling, power, and cleanup

`WallpaperFrameScheduler` coalesces input and animation requests within a frame budget. `WallpaperPowerPolicy` is used by the live engine and editor preview to derive frame-rate and motion limits from settings, battery state, Battery Saver, and lock state. Keep policy changes synchronized with the [user guide](USER_GUIDE.md#motion-and-battery) and [device checklist](ANDROID_COMPATIBILITY.md#device-validation-checklist).

- Surface readiness, engine visibility, display interactivity, and keyguard state are separate inputs.
- `PlaybackWindow` slows the scene clock and stops continuous frame requests after the selected duration. Page changes, optional touch ripples, and time-based lighting can still request redraws.
- Hidden, non-interactive, and destroyed surfaces stop continuous scheduling. A final stationary screen-off frame may be drawn if a visible surface is available.
- Still mode, disabled system animations, and critical low battery suppress motion. At zero speed, an enabled launcher offset can request a frame when a page moves.
- Power/keyguard state refreshes through broadcasts and visibility changes. Battery changes request work only when the effective policy changes.
- `LiveRenderQuality` measures draw and post time for visible, continuously animated service frames. Repeated budget misses reduce scene density. Sustained spare capacity restores detail one step at a time. Gallery tiles, editor previews and still exports use their normal resolution-based detail.
- Preview views cancel callbacks and unregister observers when no longer visible. Engine destruction removes listeners, observers, broadcasts, callbacks, and renderer resources.

`PowerPolicy.kt` provides a separate frame-budget helper. The live service and editor preview use `WallpaperPowerPolicy`.

## Wallpaper colors and local data

The service caches `WallpaperColors` from a representative render. Changes to artwork, image, framing, intensity, or dimming invalidate it. The OS and launcher choose how to use those colors and hints. [Android compatibility](ANDROID_COMPATIBILITY.md)

Imports are sampled to bound image dimensions, corrected for EXIF orientation, and copied as PNGs into private `files/wallpapers/`. Cleanup retains paths referenced by the current import, applied wallpaper, draft, or any saved look. Exports go to the destination selected through the document picker.

`LookArchive` stores a JSON manifest and numbered photo entries in a ZIP container. Imports use new IDs, validate catalog IDs and copy photos through the existing private importer. The limits are 512 looks, 2 MiB of metadata, 32 MiB per image and 256 MiB of images per archive. QR codes use ZXing locally for procedural looks only.

Weather is opt-in. [Open-Meteo geocoding](https://open-meteo.com/en/docs/geocoding-api) receives the search term and the [forecast API](https://open-meteo.com/en/docs) receives the selected city's coordinates. The phone stores the city separately from looks and archives. The engine requests weather while visible, throttles refreshes to once an hour and expires cached values after six hours.

The [manifest](../app/src/main/AndroidManifest.xml) declares live wallpaper support and the service's `BIND_WALLPAPER` protection, and requests no broad media permission. Settings uses the internet permission to check the latest public GitHub Release when opened. Echo trace uses `RECORD_AUDIO` and `MODIFY_AUDIO_SETTINGS` for its optional output-mix visualizer. Visible editor and wallpaper surfaces share one effect, retain only a short history of frequency levels, and release the effect when the last eligible surface stops. Backup is disabled. The bundled font has its own [license](../app/src/main/assets/licenses/bricolage-grotesque-OFL.txt); reference images are not app resources.
