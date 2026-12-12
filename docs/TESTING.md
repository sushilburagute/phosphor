# Testing and generated assets

[Documentation index](README.md) · [Local setup](GETTING_STARTED.md) · [Validation history](VALIDATION.md)

Run commands from the repository root using the [configured JDK and SDK](GETTING_STARTED.md#prerequisites).

## Standard checks

The [Android workflow](../.github/workflows/android.yml) runs these tasks on pushes and pull requests:

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Tests run on the JVM through JUnit and Robolectric, including native Skia graphics for renderer checks. No emulator is needed for this suite. The regular opt-in artwork/screenshot tests are skipped unless `PHOSPHOR_PREVIEWS=1` is set. An unsigned release APK is expected without [signing configuration](RELEASING.md#production-setup).

| Check | Main coverage |
| --- | --- |
| `render/WallpaperRendererTest` | Scene output, ambient movement, launcher offsets, still mode, photo framing, reveal effects, resource reuse, and label contrast. |
| Scheduler tests | Frame deadlines, coalescing, cancellation, resume, and frame caps. |
| Platform tests | Battery and power policies, lock/reveal behavior, settings round trips, and draft/active separation. |
| UI/file tests | Shared attribution and version, private image handling, PNG export, preview lifecycle, and gallery cache invalidation. |

Test source is under [`app/src/test/java/dev/sush/phosphor/`](../app/src/test/java/dev/sush/phosphor). For a focused renderer run:

```sh
./gradlew testDebugUnitTest --tests '*WallpaperRendererTest*'
```

On Windows, replace `./gradlew` with `.\gradlew.bat`. Use the unfiltered standard command before submitting code changes.

## Reports

The renderer compares each procedural scene with a reviewed grid of sampled colors in [artwork-samples.txt](../app/src/test/resources/artwork-samples.txt). Review the full `app/build/reports/phosphor-artwork.png` sheet before accepting intentional changes from `app/build/reports/artwork-samples.txt`. Keep the contrast and motion tests enabled.

For device measurements, run `node tools/benchmark-wallpapers.mjs --list` and then `node tools/benchmark-wallpapers.mjs --serial SERIAL --run` with an authorized phone. Apply each prompted look and keep the launcher visible. Restore your previous wallpaper afterwards. The script reads frame, CPU, thermal and charge counters where available. Device charge includes other apps and display power.

| File or directory | Produced by |
| --- | --- |
| `app/build/reports/tests/testDebugUnitTest/index.html` | Unit test task; inspect failures and skips here. |
| `app/build/test-results/testDebugUnitTest/` | JUnit XML results. |
| `app/build/reports/lint-results-debug.html` | `lintDebug`. |
| `app/build/reports/phosphor-artwork.png` | Renderer contact-sheet test. |
| `app/build/reports/phosphor-legibility.txt` | Launcher-label readability test. |
| `app/build/reports/previews/` | Opt-in full-resolution artwork PNGs. |
| `app/build/reports/screens/` | Opt-in Compose screenshots and icon renders. |

Readability checks score 16 label slots, the clock, and the dock for every procedural preset at three times, using a 4.5:1 contrast threshold. The check uses representative label positions. [Required contrast coverage](DESIGN_SYSTEM.md#wallpaper-readability)

## Generate artwork and app previews

macOS/Linux:

```sh
PHOSPHOR_PREVIEWS=1 ./gradlew testDebugUnitTest --tests '*ArtworkPreviewTest*' --tests '*ScreenshotTest*' --rerun-tasks
```

Windows PowerShell:

```powershell
$env:PHOSPHOR_PREVIEWS = '1'
try {
    .\gradlew.bat testDebugUnitTest --tests '*ArtworkPreviewTest*' --tests '*ScreenshotTest*' --rerun-tasks
} finally {
    Remove-Item Env:PHOSPHOR_PREVIEWS
}
```

The environment variable opts in to expensive rendering. `--rerun-tasks` prevents Gradle's up-to-date checks from skipping a run after changing only the environment. Artwork previews are 1080 × 2340. The JVM renders gallery, editor, and settings screenshots in both app themes, along with home-screen overlay and launcher icon previews.

For a smaller artwork review, set `PHOSPHOR_PREVIEW_ONLY` to a preset ID prefix. Use `PHOSPHOR_PREVIEW_TIMES` for a comma-separated list of timestamps in seconds. Clear both variables before generating the distribution assets.

Inspect these outputs for readability, cropping, motion composition, and branding placement when changing artwork or UI. Run the standard unfiltered checks afterward if you previously ran a filtered test selection.

## Build store assets

Generate both artwork and app previews first. Install Python 3 with Pillow; Python is only required for this asset step, not for building the APK. An optional isolated environment on macOS/Linux:

```sh
python3 -m venv .tools/store-venv
.tools/store-venv/bin/python -m pip install Pillow
.tools/store-venv/bin/python tools/store_assets.py
```

Windows PowerShell, with the Python launcher installed:

```powershell
py -3 -m venv .tools/store-venv
.\.tools\store-venv\Scripts\python.exe -m pip install Pillow
.\.tools\store-venv\Scripts\python.exe tools/store_assets.py
```

`.tools/` is ignored by Git. The [asset builder](../tools/store_assets.py) uses Android previews and the [Afterglow artwork master](store/source/afterglow.png) to write:

- `docs/store/play-icon-512.png` — a 512 × 512 icon from the adaptive icon layers.
- `docs/store/feature-graphic-1024x500.jpg` — the lettering-free Afterglow feature graphic.
- `docs/store/screenshots/` — nine selected JPEGs, cropped to a maximum 2:1 long/short-side ratio.
- [Editor screenshot](screenshots/editor.jpg) for the README and user guide.

The builder does not clear stale files and can skip missing screenshot inputs. Check its output and inspect every intended asset before committing. Generated reports stay under ignored build directories; `docs/store/` contains tracked distribution assets. No `ref-img/` files are used.

## Manual checks and recording results

JVM tests do not establish manufacturer picker behavior, actual launcher colors, hardware frame timing, energy use, or lock/always-on-display behavior. Use the [physical-device checklist](ANDROID_COMPATIBILITY.md#device-validation-checklist) for platform changes and releases.

To profile Long exposure, use the same release build settings, appearance, resolution, brightness and launcher on both runs. Warm up the visible wallpaper for 30 seconds, then capture at least 20 seconds while stationary and another interval while changing pages. Compare median and 95th-percentile frame intervals on Phosphor's RenderThread in Perfetto. Record whether the GPU is physical or emulated and whether adaptive detail was enabled. [Android system tracing](https://developer.android.com/topic/performance/tracing/on-device)

Record the date, exact commit, toolchain, commands, pass/fail/skip counts, lint findings, and device/firmware/launcher when reporting validation. Keep observed results in [VALIDATION.md](VALIDATION.md) separate from repeatable instructions here. Existing historical results do not verify a new commit. Frame caps alone are not a measured battery-life improvement.

## Dependency checks

The Android workflow compares each resolved release AAR and JAR with [the SHA-256 manifest](../gradle/release-runtime.sha256). For an intentional dependency change, inspect the dependency graph and confirm upstream artifacts, run ./gradlew :app:verifyRuntimeDependencies -PrefreshRuntimeChecksums=true and review the diff. CI runs without the refresh flag. This check covers release runtime artifacts. The Gradle wrapper checks its distribution separately.

## Device checks and profiling

- Run ./gradlew :app:connectedDebugAndroidTest to exercise activity recreation, retained activity checks and FileProvider sharing. To exercise cancellation and replacement of the live wallpaper, use an English disposable AVD only. Install both APKs and run adb shell am instrument -w -e disposable true dev.sush.phosphor.debug.test/androidx.test.runner.AndroidJUnitRunner. The visual workflow collects gallery screenshots at three display sizes.
- Run ./gradlew -Pperformance=true :benchmark:connectedBenchmarkAndroidTest on an idle physical phone for cold launch, scrolling and baseline profile generation. The benchmark target has its own install ID. Inspect the generated baseline-prof.txt from additional test output before copying rules into app/src/main/baseline-prof.txt. Repeat with the same device, brightness and thermal state.
- Run node tools/benchmark-wallpapers.mjs --channel debug --serial SERIAL --run --baseline --seconds 120 for a manual static-image control followed by live scenes. Record device-wide counters separately from app CPU. Confirm no continuous frames while hidden or settled. Compare frame distributions with the 33.3 ms and 16.7 ms budgets at 30 and 60 fps. Target a cold start under 1 s, less than 3% late gallery frames and look changes under 300 ms. These are targets, not measurements.
- Run ./gradlew detekt ktlint --continue for advisory Kotlin reports, and node tools/check-apk.mjs app/build/outputs/apk/release/app-release-unsigned.apk for the 3 MiB release budget. Test the desktop playground with node --test studio-web/studio.test.cjs.
- To rebuild the README animation, set PHOSPHOR_REEL=1 and run ./gradlew :app:testDebugUnitTest --tests '*SceneReelTest' --rerun-tasks followed by node tools/scene-reel.mjs. Review the generated frames before committing.
