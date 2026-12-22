# Changelog

## Unreleased

### Added

- Add Event horizon, an eclipse over a sea of clouds, and Ringlight city, a ring of light above a night bay.
- Shade the area behind home screen widgets and preview sample dark-mode widgets in the editor.
- Browse full-screen, compare scenes, recover editor drafts and organize saved looks in folders.
- Share looks and backups, preview rotation, recover deleted looks and clean up unused photos.
- Mix light, dust and linen layers, try system colors and experiment with photo depth or shaders.
- Preview five designs in the offline desktop playground and transfer settings by QR.

### Changed

- Rebuild every wallpaper with real 3D geometry, light, shadow and depth of field. Existing looks keep their settings and show the new artwork.
- Keep white widget text readable across the middle of every built-in wallpaper, and space scenes darker on OLED screens.
- Refine Starfall, Long exposure, Threshold, Solstice and Basalt with individual depth controls.
- Separate development installs and verify the production certificate before release.

### Fixed

- Keep gallery filters when swiping between designs and skip duplicate looks during restore.

## 1.1.0

- Add Pixel weave live wallpaper and editable scene palettes (8d587e1)
- Rework seven live scenes and support one- to three-color palettes (1af84c2)
- Carve Basalt columns and soften Solstice sunlight (6b3e374)

## 1.0.0

- Check for newer Phosphor releases in Settings and open the release notes and APK download.
- Let Echo trace respond to device music with an optional live frequency waterfall.

- Add scene-specific composition controls and curated wallpaper palettes. Expand ASCII, Glass, and Textures with Echo trace, Split spectrum, and Folded satin.
- Rotate selected saved looks daily or switch between a day and an evening look at chosen local times.

- Rework the wallpaper collections with ambient movement and layered launcher parallax. Retire wallpaper tap, drag, and icon-drop effects. Cache Long exposure’s orbital trail geometry.
- Keep a live preview in view while editing on phones, carry the gallery treatment into the editor, save tuned looks and frame imported photos.
- Animate the orbit mark on the native Android 12+ splash screen and fade into the app as soon as its first frame is ready. Older Android versions show the static mark; the exit respects disabled animations and Still mode.

## 0.1.1

- Remove creator branding from wallpapers, artwork previews, and exported still images.
- Keep the creator credit in Explore, the editor, and Settings, with a link to `https://sush.dev?utm_source=phosphor`.
- Display the app version and build code beside creator credits.
- Manage Android and displayed versions through `version.properties`; validate release tags and label CI artifacts with the version.

## 0.1.0

- Initial app with procedural live wallpapers, local image import, still export, favorites, adaptive editing, dynamic colors, and battery-aware motion.
