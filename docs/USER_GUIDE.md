# Using Phosphor

## Apply a wallpaper

Use the full-screen button in Explore to swipe vertically through the filtered collection. Tap the artwork to hide or show controls. Choose **Compare**, swipe to a second design and drag the divider. Choose **Edit** to start tuning.

| Explore | Editor | Android picker |
| --- | --- | --- |
| Tap a collection, then a wallpaper. | Check the artwork behind sample icons, then tap **Set live wallpaper**. | Choose where to apply it and confirm. |

<img src="store/screenshots/08-gallery-light.jpg" width="220" alt="Light-theme Explore gallery showing the All, Orbit, Aurora and ASCII filters"> <img src="screenshots/editor.jpg" width="220" alt="Long exposure open in the wallpaper editor">

Edits stay in your draft until you apply them. If Android leaves the result unclear, tap **Save wallpaper settings** only after choosing Phosphor in the picker. If Phosphor is active on both screens, **Saved → Manage saved looks → Use on lock screen** pins one saved look while the phone is locked. The switch follows Android's lock state and depends on the device showing live wallpapers there.

In **Explore**, use **Browse options** to find recent designs or filter by collection, color or style. **Browse full screen** opens a vertical gallery. Select **Compare**, swipe to a second wallpaper, then drag the divider. Choose **Edit** to open the editor. In the expanded preview, **Tune** opens the controls.

**Resume draft** in Explore returns to your last edit. Save a named look before editing something else. In **Editing options**, choose **Copy settings** and use **Paste colors and motion** on another scene. You can reset one section at a time.

## Keep a look or a photo

| To… | Use… |
| --- | --- |
| Bookmark a wallpaper | The heart beside its title in **Explore**. |
| Keep a tuned version | **Save look** in the editor. Reopen it from **Saved** to update it or **Save a copy**. |
| Rotate saved looks | Save at least two looks. In **Saved → Rotation**, choose **Daily** for midnight or hourly intervals, weekdays and shuffle. **Day and evening** switches at two local times. Check the rotation preview before saving. |
| Frame a photo | **Explore → Import photo**. Choose a JPEG, PNG, or WebP, then move the target in **Photo framing**. Save the look to keep its crop. |
| Export the current look | Choose screen size, standard, 4K or custom dimensions up to 12 MP for PNG. Animated looks can export a silent four-second MP4 on supported devices. |

### Organize and recover

Open **Saved → Manage saved looks → Organize and recover looks**. Tap a row to select it. Select one look to rename or move it up or down. Select several to duplicate, share, delete or move to a folder. Enter a folder name to create it, or choose **Unfiled** to remove the folder assignment. Folder filters appear in Saved.

Open **Recently deleted** to restore selected looks or delete them permanently. Removed looks keep their photos until permanent deletion. In **Private photo storage**, clear unused copies or remove the latest import from Explore. Photos used by active wallpapers, drafts and saved or recoverable looks are protected. The original file on your phone stays untouched.

### Share or back up

Under **Manage saved looks**, export one look or back up all saved looks and palettes as a `.phosphor` file. Photo looks include their private image copies. Only share these files with trusted recipients. Imports skip matching looks and leave your active wallpaper, rotation and city unchanged. Back up before clearing storage or uninstalling the app.

For a procedural look, share a screenshot of its QR code. On the receiving phone, choose **Read QR from image**. The code includes the name, folder and settings. This also works with QR images from the [desktop playground](../studio-web/README.md). No camera permission is needed.

Long-press the app icon for shortcuts. The **Next look** Quick Settings tile and widget cycle through saved looks when Phosphor is active.

## Tune a scene

**Starfall**, **Long exposure**, **Threshold**, **Solstice** and **Basalt** each have a **Live colors** switch under **Color palette**. It changes the light within the scene as it moves. Turn it off to keep the animation with steadier colors. One- and two-color custom palettes keep their own tint.

Open **Palette library** to try colors chosen for the current design. For Basalt, try **Obsidian** for graphite and silver, **Malachite** for mineral green and gold, or **Volcanic glass** for violet and orange. Each choice becomes an editable three-color palette.

**New variation** changes framing and animation phase. Save the look to keep the same variation. **Time** uses a local 24-hour lighting cycle. **System** dims the scene in dark mode. **Shade behind widgets** darkens the clock, widget and dock areas independently. Turn on the home screen preview to check them against sample dark-mode widgets.

**Local weather** is optional. Searching sends the entered name to [Open-Meteo](https://open-meteo.com/). When a weather wallpaper is visible, Phosphor uses the selected city coordinates to check conditions up to once per hour. No GPS permission is required. An offline reading expires after six hours. **Change or forget city** clears the shared location for all looks.

Adjust **Trail length** in Starfall, **Pole position** in Long exposure, **Bowl width** in Threshold, **Sun height** in Solstice or **Mineral sheen** in Basalt. In **Textures → Pixel weave**, adjust **Pixel spacing** to make the curved bands of flickering squares finer or coarser.

Under **Color palette**, open **Custom** and choose **1 color** for a monochrome tint, **2 colors** to set the shadows and highlights, or **3 colors** for a background and two independent accents. Tap a swatch to adjust it with RGB sliders or enter a six-digit hex value, then tap **Use color**. Switching counts keeps your swatches. Use **Save look** to keep a color combination.

Under **Advanced**, try **Adaptive shading** for clock and dock readability. **Sunlight** follows the selected weather city or local time. **Seasonal tones**, **Charging glow** and **Battery tones** respond to the date and power state. **Studio layers** adds soft light, dust and linen. **Experimental shader** adds detail to supported scenes on Android 13+ hardware surfaces. Still exports can look different.

For photos, try **Subject depth** with a subject against a plain background. The phone estimates the foreground locally. Imported photos have controls for **Shadows**, **Highlights**, and **Floating lights**. **Original** shows the photo in its natural colors.

In Echo trace, Solstice, Basalt or Starfall, enable **React to music** and grant audio permission. Echo trace shows bass on the left and treble on the right. Android supplies playback frequencies. Silence, gallery thumbnails, and still exports use the ambient design.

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
