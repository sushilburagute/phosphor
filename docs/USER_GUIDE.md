# Using Phosphor

## Apply a wallpaper

| Explore | Editor | Android picker |
| --- | --- | --- |
| Tap a collection, then a wallpaper. | Check the artwork behind sample icons, then tap **Set live wallpaper**. | Choose where to apply it and confirm. |

<img src="store/screenshots/08-gallery-light.jpg" width="220" alt="Light-theme Explore gallery showing the All, Orbit, Aurora and ASCII filters"> <img src="screenshots/editor.jpg" width="220" alt="Long exposure open in the wallpaper editor">

Edits stay in your draft until you apply them. If Android leaves the result unclear, tap **Save wallpaper settings** only after choosing Phosphor in the picker. If Phosphor is active on both screens, **Saved → Manage saved looks → Use on lock screen** pins one saved look while the phone is locked. The switch follows Android's lock state and depends on the device showing live wallpapers there.

In **Explore**, open the sliders menu to revisit recent designs, edit the current wallpaper, filter by style or try **Surprise me**. Subtle motion and Interactive apply starting settings to the designs. Expand the preview and swipe sideways to browse. Hold to compare with the version you opened. Tap the clock or home icon to try overlays.

## Keep a look or a photo

| To… | Use… |
| --- | --- |
| Bookmark a wallpaper | The heart beside its title in **Explore**. |
| Keep a tuned version | **Save look** in the editor. Reopen it from **Saved** to update it or **Save a copy**. |
| Rotate saved looks | Save at least two looks. In **Saved → Rotation**, choose **Daily** for midnight or hourly intervals, weekdays and shuffle. **Day and evening** switches at two local times. |
| Frame a photo | **Explore → Import photo**. Choose a JPEG, PNG, or WebP, then move the target in **Photo framing**. Save the look to keep its crop. |
| Export the current look | Choose screen size, standard, 4K or custom dimensions up to 12 MP for PNG. Animated looks can export a silent four-second MP4 on supported devices. |

Phosphor keeps a private copy of each imported photo. Clearing app storage or uninstalling removes these copies and saved looks.

**Saved → Manage saved looks** exports one look or backs up all looks and palettes as a `.phosphor` file. Photo looks include private images in the archive. Store it somewhere trusted. Import adds copies and leaves your active wallpaper, rotation and city unchanged. For a procedural look, take a screenshot of its QR code and import the image on another phone. QR codes contain settings and the look name. No camera permission is needed.

Long-press the app icon for shortcuts. The **Next look** Quick Settings tile and widget cycle through saved looks when Phosphor is active.

## Tune a scene

**Starfall**, **Long exposure**, **Threshold**, **Solstice** and **Basalt** each have a **Live colors** switch under **Color palette**. It changes the light within the scene as it moves. Turn it off to keep the animation with steadier colors. One- and two-color custom palettes keep their own tint.

Open **Palette library** to try colors chosen for the current design. For Basalt, try **Obsidian** for graphite and silver, **Malachite** for mineral green and gold, or **Volcanic glass** for violet and orange. Each choice becomes an editable three-color palette.

**New variation** changes framing and animation phase. Save the look to keep the same variation. **Time** uses a local 24-hour lighting cycle. **System** dims the scene in dark mode. **Shade clock and dock** darkens either edge independently.

**Local weather** is optional. Searching sends the entered name to [Open-Meteo](https://open-meteo.com/). When a weather wallpaper is visible, Phosphor uses the selected city coordinates to check conditions up to once per hour. No GPS permission is required. An offline reading expires after six hours. **Change or forget city** clears the shared location for all looks.

Use the scene slider to change the composition, such as the ring angle in Ringfall or the rib spacing in Fluted glass. In **Textures → Pixel weave**, adjust **Pixel spacing** to make the curved bands of flickering squares finer or coarser.

Under **Color palette**, open **Custom** and choose **1 color** for a monochrome tint, **2 colors** to set the shadows and highlights, or **3 colors** for a background and two independent accents. Tap a swatch to adjust it with RGB sliders or enter a six-digit hex value, then tap **Use color**. Switching counts keeps your swatches. Use **Save look** to keep a color combination.

Imported photos have controls for **Shadows**, **Highlights**, and **Floating lights**. **Original** shows the photo in its natural colors.

For **ASCII → Echo trace**, enable **Motion → React to music** and grant audio permission. Play music to see bass on the left and treble on the right. Android supplies playback frequencies. Silence, gallery thumbnails, and still exports use the ambient design.

## Motion and battery

| For this effect | Adjust |
| --- | --- |
| Quieter artwork behind icons | **Calm the artwork** to darken it. |
| Slower or subtler movement | Lower **Speed** or **Intensity**. **Still mode** freezes the scene. |
| Depth as you swipe or tilt | Enable **Home-screen parallax**. Add **Tilt parallax** on phones with an accelerometer. Both need motion enabled. |
| A reveal when the screen wakes | Enable **Light up on wake**. Tap replay to preview it. **Lock and unlock animation** controls the lock transition. |
| Short bursts of motion | **Settle** slows the scene over 12 seconds after it appears. **Unlock** plays it for five seconds after unlocking. The editor keeps playing while you tune. |
| Respond to gestures | Enable **Touch ripples**. Touch delivery depends on the launcher. |
| Smoother motion or fewer frames | Choose **15**, **30**, or **60 fps** under **Frame rate**. |

Battery Saver and the visible lock screen cap animation at 15 fps. With **Save battery when low**, an unplugged phone slows at 20% and holds still at 5%. Animation stops when hidden or screen-off.

## Check for updates

Open **Settings** and scroll to the installed version. When a newer version is available, **View release and download APK** opens its GitHub release page. **Check again** retries the check after an offline or unavailable response.

## Change colors

**Settings → App appearance** changes the app theme. **Use your phone’s colors** follows the Android 12+ system palette. Use the editor’s **Color palette** to recolor a wallpaper.

For launcher colors, open **Wallpaper & style** on Pixel or **Wallpaper and style → Color palette** on Samsung. If your launcher only offers colors for photos, try applying an exported still, choosing its palette, then reapplying Phosphor.

[Android compatibility](ANDROID_COMPATIBILITY.md) · [Build and install](GETTING_STARTED.md) · [Documentation index](README.md)
