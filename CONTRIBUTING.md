# Contributing to Phosphor

Start with [local setup](docs/GETTING_STARTED.md) and the [architecture guide](docs/ARCHITECTURE.md). Use the checked-in Gradle wrapper with JDK 17, SDK Platform 36, and Build Tools 35.0.0.

## Make a change

1. Create a branch from the current `main`.
2. Keep the change focused and use the existing Kotlin and Compose conventions.
3. Run the checks below. For artwork or UI changes, also generate and inspect the [opt-in previews](docs/TESTING.md#generate-artwork-and-app-previews).
4. Open a pull request explaining the problem, resulting behavior, checks run, and any remaining device checks. Include images for visual changes and the exact device/OS/launcher for on-device checks.

macOS/Linux:

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Release builds are unsigned unless you supply [release signing](docs/RELEASING.md#production-setup). The [testing guide](docs/TESTING.md) explains reports, focused runs, and what JVM tests cannot establish. For documentation-only changes, check commands against their source configuration, verify relative links and state if app tests were skipped.

## Preserve these behaviors

- Keep wallpaper rendering offline and permissions minimal. Avoid per-frame disk access, image decoding, and unbounded allocations.
- Give each wallpaper engine its own renderer. Release resources and stop scheduling frames when hidden or non-interactive. Launcher offsets share the animation frame budget.
- Keep draft settings separate from the applied wallpaper. Dismissing a system preview must not apply the draft.
- Respect still mode, disabled system animations, system Battery Saver, and automatic low-battery settings.
- Keep wallpapers, artwork previews, and exports free of branding. Preserve the clickable `made by sush.dev` credit and installed version in Explore, the editor, and Settings.
- Keep persisted preset IDs stable. Renaming an ID requires a migration, including any saved favorites.

## Add a wallpaper preset

Start with the [scene implementation guide](docs/SCENES.md). For a concrete example, trace Starfall from `WallpaperCatalog` through `Scene.STARFALL` to `NightSky.starfall`. Keep its stored ID independent from its display name.

For review, include a still and a short motion sample at the same seed. Show the stock palette, a custom tint and a quiet frame behind launcher text. Check `WallpaperRendererTest.launcherLabelsStayReadable`, still mode and both orientations. Record the target device and frame rate for any performance claims. Include [reference provenance](docs/REFERENCES.md) when you use visual inspiration.

For desktop changes, run `node --test studio-web/studio.test.cjs` and check an exported QR image in Android’s Saved screen.

UI changes follow the [design system](docs/DESIGN_SYSTEM.md): use theme tokens and `ic_*` vector glyphs, follow its ember color rules for the live marker, brand light trail, and saved heart, and check large text and wide windows.

Platform changes follow the [device checklist](docs/ANDROID_COMPATIBILITY.md#device-validation-checklist). State which Android and One UI versions were actually tested. Use public APIs and describe device restrictions.

## Report a bug

Include:

- Device model, Android version, launcher, and One UI version if applicable.
- App version and build code shown in Settings.
- Preset, day/night treatment, motion settings, and battery/Battery Saver state.
- Reproduction steps, expected behavior, and actual behavior.
- Whether it occurs in the app preview, Android's system preview, or the applied wallpaper.
- A screenshot or short recording if helpful, with personal information removed.

## Versions and contributed files

Version names and Android version codes live in [`version.properties`](version.properties). For a release, follow [Releasing](docs/RELEASING.md) and record user-facing changes in [CHANGELOG.md](CHANGELOG.md).

Do not copy `ref-img/` into application or store assets. Third-party contributions need a source, author, redistribution license, and attribution. The MIT license covers source and original procedural artwork; it does not license the reference images or personal imports.

Never commit personal images, signing keys or passwords, local SDK paths, or device logs containing personal data.
